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
 * Handles optional local-hosting multiplayer helpers while leaving normal cloud/VPS/panel hosts untouched:
 * - Opt-in pure-Java LAN world auto-discovery (network.lan-broadcast, default false)
 * - Opt-in pure-Java UPnP auto port-forward with IGDv2/IGDv1 &amp; CGNAT detection (network.auto-upnp, default false)
 * - Per-IP login rate-limiting (security.connection-throttle-per-ip, default false)
 * - Opt-in /ikaris playit plugin downloader for CGNAT / mobile-hotspot hosts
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

    public record HostStatus(
            boolean containerOrPanel,
            String lanIp,
            int port,
            boolean lanBroadcastActive,
            String upnpStatus,
            boolean cgnatDetected,
            String externalIp,
            boolean playitInstalled
    ) {}

    private static volatile String upnpControlUrl = null;
    private static volatile String upnpServiceType = null;
    private static volatile int upnpMappedPort = -1;
    private static volatile String upnpStatus = "OFF";
    private static volatile boolean cgnatDetected = false;
    private static volatile String externalIp = "";

    private IkarisNetworkManager() {}

    public static void register(Plugin plugin) {
        if (plugin != null) {
            Bukkit.getPluginManager().registerEvents(INSTANCE, plugin);
        }
    }

    public static void onBootAsync() {
        int port = Bukkit.getPort() > 0 ? Bukkit.getPort() : 25565;
        boolean panel = isContainerOrPanelHost();
        if (IkarisConfig.lanBroadcast()) {
            IkarisLanBroadcaster.configure(true, safeMotd(), port);
        }
        if (!IkarisConfig.autoUpnp()) {
            upnpStatus = "OFF";
            return;
        }
        if (panel) {
            upnpStatus = "Skipped (VPS/panel host)";
            LOGGER.info("[IkarisMC UPnP] Container/panel host detected; skipping UPnP (normal host mode).");
            return;
        }
        upnpStatus = "Checking router...";
        IkarisExecutors.runIo(IkarisNetworkManager::tryOpenUpnp);
    }

    public static void onShutdown() {
        IkarisLanBroadcaster.stop();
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
            upnpStatus = "Closed on shutdown";
        }
    }

    public static String safeMotd() {
        try {
            String m = Bukkit.getMotd();
            return (m == null || m.isBlank()) ? "IkarisMC Server" : m;
        } catch (Throwable ignored) {
            return "IkarisMC Server";
        }
    }

    public static HostStatus hostStatus() {
        int port = 25565;
        try {
            if (Bukkit.getPort() > 0) port = Bukkit.getPort();
        } catch (Throwable ignored) {}
        boolean playit = Files.isRegularFile(Path.of("plugins", "playit-minecraft-plugin.jar"));
        return new HostStatus(
                isContainerOrPanelHost(),
                localLanIp(),
                port,
                IkarisLanBroadcaster.isActive(),
                upnpStatus,
                cgnatDetected,
                externalIp,
                playit
        );
    }

    /** True when running inside Docker/Pterodactyl/Kubernetes so local-host helpers auto-skip. */
    public static boolean isContainerOrPanelHost() {
        if (System.getenv("PTERODACTYL_SERVER_UUID") != null
                || System.getenv("PTERODACTYL_ALLOCATION_IP") != null
                || System.getenv("KUBERNETES_SERVICE_HOST") != null) {
            return true;
        }
        try {
            if (Files.exists(Path.of("/.dockerenv"))) return true;
            Path cgroup = Path.of("/proc/1/cgroup");
            if (Files.isReadable(cgroup)) {
                String text = Files.readString(cgroup, StandardCharsets.UTF_8);
                if (text.contains("docker") || text.contains("kubepods") || text.contains("containerd") || text.contains("/lxc/")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** True if {@code ip} is RFC 6598 CGNAT (100.64.0.0/10), RFC 1918 private, or loopback. */
    public static boolean isCgnatOrPrivateIp(String ip) {
        if (ip == null || ip.isBlank()) return false;
        String[] parts = ip.trim().split("\\.");
        if (parts.length != 4) return false;
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            if (a == 10 || a == 127 || a == 0) return true;
            if (a == 192 && b == 168) return true;
            if (a == 172 && b >= 16 && b <= 31) return true;
            if (a == 100 && b >= 64 && b <= 127) return true; // RFC 6598 carrier-grade NAT
            return false;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /** Best-effort LAN IPv4 address used for same-Wi-Fi joins (avoids 127.0.1.1 on Linux). */
    public static String localLanIp() {
        try (DatagramSocket s = new DatagramSocket()) {
            s.connect(InetAddress.getByName("1.1.1.1"), 53); // UDP connect sends no packets
            String addr = s.getLocalAddress().getHostAddress();
            if (addr != null && !addr.startsWith("0.") && !addr.startsWith("127.")) return addr;
        } catch (Throwable ignored) {
        }
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Throwable ignored) {
            return "127.0.0.1";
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
                upnpStatus = "No UPnP router answered (forward port manually or run /ikaris playit)";
                LOGGER.info("[IkarisMC UPnP] No UPnP router answered. Forward the port on your router manually or run /ikaris playit.");
                return;
            }

            String desc = httpGet(location);
            String[] serviceInfo = parseControlUrl(location, desc);
            if (serviceInfo == null) {
                upnpStatus = "Router found but WANIP/WANPPP control URL missing";
                return;
            }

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
            String extIp = m.find() ? m.group(1).trim() : "";
            externalIp = extIp;
            cgnatDetected = isCgnatOrPrivateIp(extIp);
            if (cgnatDetected) {
                upnpStatus = "CGNAT detected (" + extIp + ") — use /ikaris playit";
                LOGGER.warn("[IkarisMC UPnP] Port {} mapped, but router WAN IP {} is CGNAT/private. Friends over the internet cannot reach you directly — run /ikaris playit.", port, extIp);
            } else {
                String shown = extIp.isEmpty() ? "PublicIP" : extIp;
                upnpStatus = "Open (" + shown + ":" + port + ")";
                LOGGER.info("[IkarisMC UPnP] Opened port {} on router. Friends can join via: {}:{}", port, shown, port);
            }
        } catch (Throwable t) {
            upnpStatus = "Unavailable (" + t.getMessage() + ")";
            LOGGER.info("[IkarisMC UPnP] Could not open a port automatically ({}). Forward the port on your router manually or run /ikaris playit.", t.getMessage());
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
        String[] targets = {
                "urn:schemas-upnp-org:device:InternetGatewayDevice:2",
                "urn:schemas-upnp-org:device:InternetGatewayDevice:1"
        };
        for (String target : targets) {
            String search = "M-SEARCH * HTTP/1.1\r\n"
                    + "HOST: 239.255.255.250:1900\r\n"
                    + "MAN: \"ssdp:discover\"\r\n"
                    + "MX: 1\r\n"
                    + "ST: " + target + "\r\n\r\n";
            try (DatagramSocket sock = new DatagramSocket()) {
                sock.setSoTimeout(1000);
                byte[] data = search.getBytes(StandardCharsets.UTF_8);
                DatagramPacket pkt = new DatagramPacket(data, data.length, InetAddress.getByName("239.255.255.250"), 1900);
                sock.send(pkt);
                byte[] buf = new byte[2048];
                DatagramPacket resp = new DatagramPacket(buf, buf.length);
                sock.receive(resp);
                String text = new String(resp.getData(), 0, resp.getLength(), StandardCharsets.UTF_8);
                String loc = extractLocationHeader(text);
                if (loc != null) return loc;
            } catch (Throwable ignored) {
            }
        }
        return null;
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

    static String[] parseControlUrl(String baseLocation, String xml) {
        String[] services = {
                "urn:schemas-upnp-org:service:WANIPConnection:2",
                "urn:schemas-upnp-org:service:WANIPConnection:1",
                "urn:schemas-upnp-org:service:WANPPPConnection:1"
        };
        for (String svc : services) {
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
