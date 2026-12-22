package com.ikaris.core.network;

import com.ikaris.core.concurrent.IkarisExecutors;
import com.ikaris.core.IkarisServerHooks;
import com.ikaris.core.config.IkarisConfig;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Handles:
 * - Opt-in pure-Java UPnP auto port-forward (network.auto-upnp)
 * - Per-IP connection &amp; server-list ping rate-limiting (security.connection-throttle-per-ip, default 1/sec, max 5/sec)
 * - Opt-in /ikaris playit plugin downloader for CGNAT / USB-tethering hosts
 */
public final class IkarisNetworkManager implements Listener {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisNetworkManager.class);
    private static final IkarisNetworkManager INSTANCE = new IkarisNetworkManager();
    private static final String PLAYIT_URL = "https://github.com/playit-cloud/playit-minecraft-plugin/releases/latest/download/playit-minecraft-plugin.jar";
    private static final AtomicBoolean PLAYIT_DOWNLOADING = new AtomicBoolean(false);
    private static final Map<InetAddress, long[]> LOGIN_WINDOW = new ConcurrentHashMap<>();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private static final Pattern LOCATION_PATTERN = Pattern.compile("(?im)^LOCATION:\\s*(.+)$");
    private static final int MAX_LOGIN_WINDOW = 4096;

    private static volatile String upnpControlUrl = null;
    private static volatile String upnpServiceType = null;
    private static volatile int upnpMappedPort = -1;

    private IkarisNetworkManager() {}

    public static void register(Plugin plugin) {
        if (plugin != null) {
            Bukkit.getPluginManager().registerEvents(INSTANCE, plugin);
        }
    }

    public static void onBootAsync() {
        if (!IkarisConfig.autoUpnp()) return;
        IkarisExecutors.runIo(IkarisNetworkManager::tryOpenUpnp);
    }

    public static void onShutdown() {
        if (upnpControlUrl != null && upnpServiceType != null && upnpMappedPort > 0) {
            try {
                String svc = escapeXml(upnpServiceType);
                String body = "<u:DeletePortMapping xmlns:u=\"" + svc + "\">"
                        + "<NewRemoteHost></NewRemoteHost>"
                        + "<NewExternalPort>" + upnpMappedPort + "</NewExternalPort>"
                        + "<NewProtocol>TCP</NewProtocol>"
                        + "</u:DeletePortMapping>";
                sendSoap(upnpControlUrl, upnpServiceType, "DeletePortMapping", body, 800);
                LOGGER.info("[IkarisMC UPnP] Closed port {} on router.", upnpMappedPort);
            } catch (Throwable ignored) {}
            upnpMappedPort = -1;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (!IkarisConfig.connectionThrottlePerIp()) return;
        if (isRateLimited(LOGIN_WINDOW, event.getAddress(), IkarisConfig.maxConnectionsPerIpPerSec(), System.currentTimeMillis())) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    ChatColor.RED + "Too many connections from your IP. Please wait a second.");
        }
    }

    static boolean isRateLimited(Map<InetAddress, long[]> window, InetAddress addr, int maxPerSec, long now) {
        if (addr == null || addr.isLoopbackAddress()) return false;
        if (window.size() >= MAX_LOGIN_WINDOW && !window.containsKey(addr)) {
            window.entrySet().removeIf(entry -> (now - entry.getValue()[0]) >= 1000L);
            if (window.size() >= MAX_LOGIN_WINDOW) {
                // Still saturated with active attackers in the current second: throttle unknown burst IPs instead of wiping history.
                return true;
            }
        }
        long[] state = window.compute(addr, (k, v) -> {
            if (v == null || (now - v[0]) >= 1000L) {
                return new long[]{now, 1L};
            }
            v[1]++;
            return v;
        });
        return state[1] > maxPerSec;
    }

    public static void installPlayitAsync(CommandSender sender) {
        if (!PLAYIT_DOWNLOADING.compareAndSet(false, true)) {
            sender.sendMessage(ChatColor.YELLOW + "Playit.gg download is already in progress.");
            return;
        }
        sender.sendMessage(ChatColor.AQUA + "Downloading official Playit.gg plugin into plugins/...");
        IkarisExecutors.runIo(() -> {
            Path tmp = null;
            try {
                Path pluginsDir = Path.of("plugins");
                Files.createDirectories(pluginsDir);
                Path target = pluginsDir.resolve("playit-minecraft-plugin.jar");
                tmp = pluginsDir.resolve("playit-minecraft-plugin.jar.part");

                HttpRequest req = HttpRequest.newBuilder(URI.create(PLAYIT_URL))
                        .timeout(Duration.ofSeconds(30))
                        .header("User-Agent", "IkarisMC/" + com.ikaris.core.IkarisBrand.VERSION)
                        .GET()
                        .build();
                HttpResponse<Path> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofFile(tmp));
                if (resp.statusCode() >= 200 && resp.statusCode() < 300 && Files.size(tmp) > 10_000L) {
                    try {
                        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                    tmp = null;
                    sendToSender(sender, ChatColor.GREEN + "Installed plugins/playit-minecraft-plugin.jar!");
                    sendToSender(sender, ChatColor.YELLOW + "Restart the server, then open the Playit claim link in console to get your *.joinmc.link address.");
                } else {
                    sendToSender(sender, ChatColor.RED + "Failed to download Playit.gg plugin (HTTP " + resp.statusCode() + ").");
                }
            } catch (Exception ex) {
                sendToSender(sender, ChatColor.RED + "Playit.gg download failed: " + ex.getMessage());
            } finally {
                if (tmp != null) {
                    try { Files.deleteIfExists(tmp); } catch (Exception ignored) {}
                }
                PLAYIT_DOWNLOADING.set(false);
            }
        }).whenComplete((ignored, failure) -> {
            if (failure != null) {
                PLAYIT_DOWNLOADING.set(false);
                sendToSender(sender, ChatColor.RED + "Playit.gg download could not be queued: " + failure.getMessage());
            }
        });
    }

    private static void sendToSender(CommandSender sender, String message) {
        if (Bukkit.isPrimaryThread()) {
            if (sender instanceof org.bukkit.entity.Player pl && !pl.isOnline()) return;
            sender.sendMessage(message);
            return;
        }
        Plugin plugin = IkarisServerHooks.internalPlugin();
        if (plugin != null && plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (sender instanceof org.bukkit.entity.Player pl && !pl.isOnline()) return;
                sender.sendMessage(message);
            });
        }
    }

    private static void tryOpenUpnp() {
        try {
            int port = Bukkit.getPort() > 0 ? Bukkit.getPort() : 25565;
            String location = discoverGatewayLocation();
            if (location == null) {
                LOGGER.info("[IkarisMC UPnP] No UPnP router answered. Forward the port on your router manually.");
                return;
            }

            String desc = httpGet(location);
            String[] serviceInfo = parseControlUrl(location, desc);
            if (serviceInfo == null) return;

            String controlUrl = serviceInfo[0];
            String serviceType = serviceInfo[1];
            String localIp = lanAddressFor(location);
            String svc = escapeXml(serviceType);

            String addBody = "<u:AddPortMapping xmlns:u=\"" + svc + "\">"
                    + "<NewRemoteHost></NewRemoteHost>"
                    + "<NewExternalPort>" + port + "</NewExternalPort>"
                    + "<NewProtocol>TCP</NewProtocol>"
                    + "<NewInternalPort>" + port + "</NewInternalPort>"
                    + "<NewInternalClient>" + escapeXml(localIp) + "</NewInternalClient>"
                    + "<NewEnabled>1</NewEnabled>"
                    + "<NewPortMappingDescription>IkarisMC</NewPortMappingDescription>"
                    + "<NewLeaseDuration>0</NewLeaseDuration>"
                    + "</u:AddPortMapping>";
            sendSoap(controlUrl, serviceType, "AddPortMapping", addBody, 1500);

            upnpControlUrl = controlUrl;
            upnpServiceType = serviceType;
            upnpMappedPort = port;

            String ipResp = sendSoap(controlUrl, serviceType, "GetExternalIPAddress",
                    "<u:GetExternalIPAddress xmlns:u=\"" + svc + "\"/>", 1500);
            Matcher m = Pattern.compile("<NewExternalIPAddress>([^<]+)</NewExternalIPAddress>").matcher(ipResp);
            String extIp = m.find() ? m.group(1).trim() : "PublicIP";
            LOGGER.info("[IkarisMC UPnP] Opened port {} on router. Friends can join via: {}:{}", port, extIp, port);
        } catch (Throwable t) {
            LOGGER.info("[IkarisMC UPnP] Could not open a port automatically ({}). Forward the port on your router manually.", t.getMessage());
        }
    }

    /** The LAN address that routes towards the gateway (InetAddress.getLocalHost() often returns 127.0.1.1). */
    private static String lanAddressFor(String gatewayLocation) throws Exception {
        String host = URI.create(gatewayLocation).getHost();
        try (DatagramSocket s = new DatagramSocket()) {
            s.connect(InetAddress.getByName(host), 1900);
            String addr = s.getLocalAddress().getHostAddress();
            if (addr != null && !addr.startsWith("0.") && !addr.startsWith("127.")) return addr;
        }
        return InetAddress.getLocalHost().getHostAddress();
    }

    private static String discoverGatewayLocation() {
        String search = "M-SEARCH * HTTP/1.1\r\n"
                + "HOST: 239.255.255.250:1900\r\n"
                + "MAN: \"ssdp:discover\"\r\n"
                + "MX: 1\r\n"
                + "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n";
        try (DatagramSocket sock = new DatagramSocket()) {
            sock.setSoTimeout(1200);
            byte[] data = search.getBytes(StandardCharsets.UTF_8);
            DatagramPacket pkt = new DatagramPacket(data, data.length, InetAddress.getByName("239.255.255.250"), 1900);
            sock.send(pkt);
            byte[] buf = new byte[2048];
            DatagramPacket resp = new DatagramPacket(buf, buf.length);
            sock.receive(resp);
            String text = new String(resp.getData(), 0, resp.getLength(), StandardCharsets.UTF_8);
            return extractLocationHeader(text);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static String extractLocationHeader(String ssdpResponse) {
        if (ssdpResponse == null) return null;
        Matcher m = LOCATION_PATTERN.matcher(ssdpResponse);
        return m.find() ? m.group(1).trim() : null;
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) URI.create(urlStr).toURL().openConnection();
        conn.setConnectTimeout(1500);
        conn.setReadTimeout(1500);
        try (var in = conn.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String[] parseControlUrl(String baseLocation, String xml) {
        for (String svc : new String[]{"urn:schemas-upnp-org:service:WANIPConnection:1", "urn:schemas-upnp-org:service:WANPPPConnection:1"}) {
            int idx = xml.indexOf(svc);
            if (idx < 0) continue;
            int end = xml.indexOf("</service>", idx);
            if (end < 0) continue;
            String block = xml.substring(idx, end);
            Matcher m = Pattern.compile("<controlURL>([^<]+)</controlURL>").matcher(block);
            if (m.find()) {
                String resolved = URI.create(baseLocation).resolve(m.group(1).trim()).toString();
                return new String[]{resolved, svc};
            }
        }
        return null;
    }

    private static String sendSoap(String controlUrl, String serviceType, String action, String body, int timeoutMs) throws Exception {
        String envelope = "<?xml version=\"1.0\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
                + "<s:Body>" + body + "</s:Body></s:Envelope>";
        HttpURLConnection conn = (HttpURLConnection) URI.create(controlUrl).toURL().openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"");
        conn.setRequestProperty("SOAPAction", "\"" + serviceType + "#" + action + "\"");
        try (OutputStream out = conn.getOutputStream()) {
            out.write(envelope.getBytes(StandardCharsets.UTF_8));
        }
        try (var in = conn.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
