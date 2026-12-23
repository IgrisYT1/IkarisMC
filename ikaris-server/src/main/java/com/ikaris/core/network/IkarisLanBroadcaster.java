package com.ikaris.core.network;

import com.ikaris.core.concurrent.IkarisExecutors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.MulticastSocket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Pure-Java opt-in Minecraft LAN world announcer (default OFF).
 *
 * Broadcasts the standard {@code [MOTD]...[/MOTD][AD]<port>[/AD]} UDP multicast packet
 * to {@code 224.0.2.60:4445} every 1.5 s so players on the same Wi-Fi/Ethernet/hotspot
 * see the server automatically under Multiplayer -&gt; LAN Worlds.
 *
 * Automatically skips inside cloud/panel containers so normal hosted servers stay silent.
 */
public final class IkarisLanBroadcaster {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisLanBroadcaster.class);
    static final String MULTICAST_GROUP = "224.0.2.60";
    static final int MULTICAST_PORT = 4445;

    private static volatile ScheduledFuture<?> task;
    private static volatile MulticastSocket socket;
    private static volatile InetAddress groupAddr;
    private static volatile boolean active = false;
    private static volatile String lastMotd = "";
    private static volatile int lastPort = 25565;

    private IkarisLanBroadcaster() {}

    /** Builds the exact LAN announcement payload understood by vanilla Minecraft clients. */
    public static String formatPacket(String motd, int port) {
        String cleanMotd = (motd == null || motd.isBlank()) ? "IkarisMC Server" : motd
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replace("[/MOTD]", "")
                .replace("[MOTD]", "")
                .trim();
        if (cleanMotd.isEmpty()) cleanMotd = "IkarisMC Server";
        int safePort = Math.max(1, Math.min(65535, port));
        return "[MOTD]" + cleanMotd + "[/MOTD][AD]" + safePort + "[/AD]";
    }

    public static synchronized void configure(boolean enabled, String motd, int port) {
        if (!enabled) {
            stop();
            return;
        }
        if (IkarisNetworkManager.isContainerOrPanelHost()) {
            stop();
            LOGGER.info("[IkarisMC LAN] Container/panel host detected; skipping LAN multicast broadcast (normal host mode).");
            return;
        }
        String safeMotd = (motd == null || motd.isBlank()) ? "IkarisMC Server" : motd;
        int safePort = port > 0 ? port : 25565;
        if (active && safePort == lastPort && safeMotd.equals(lastMotd)) {
            return;
        }
        stop();
        try {
            InetAddress group = InetAddress.getByName(MULTICAST_GROUP);
            MulticastSocket sock = new MulticastSocket();
            sock.setTimeToLive(1); // strictly same local subnet — never leaves the LAN
            byte[] payload = formatPacket(safeMotd, safePort).getBytes(StandardCharsets.UTF_8);
            socket = sock;
            groupAddr = group;
            lastMotd = safeMotd;
            lastPort = safePort;
            active = true;
            task = IkarisExecutors.scheduledPool().scheduleAtFixedRate(() -> {
                try {
                    MulticastSocket s = socket;
                    InetAddress g = groupAddr;
                    if (!active || s == null || g == null || s.isClosed()) return;
                    s.send(new DatagramPacket(payload, payload.length, g, MULTICAST_PORT));
                } catch (Throwable t) {
                    LOGGER.debug("[IkarisMC LAN] Broadcast tick skipped: {}", t.getMessage());
                }
            }, 1000L, 1500L, TimeUnit.MILLISECONDS);
            LOGGER.info("[IkarisMC LAN] Broadcasting on local network ({}:{}) for port {}.", MULTICAST_GROUP, MULTICAST_PORT, safePort);
        } catch (Throwable t) {
            stop();
            LOGGER.info("[IkarisMC LAN] LAN broadcast unavailable ({}); continuing in normal host mode.", t.getMessage());
        }
    }

    public static synchronized void stop() {
        active = false;
        if (task != null) {
            task.cancel(false);
            task = null;
        }
        if (socket != null) {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
            socket = null;
        }
        groupAddr = null;
    }

    public static boolean isActive() {
        return active;
    }
}
