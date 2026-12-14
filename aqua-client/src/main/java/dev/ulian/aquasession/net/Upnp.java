package dev.ulian.aquasession.net;
//#if MC >= 1.21.11

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Minimal UPnP IGD client: asks the home router to open a TCP port so a friend can connect. */
public final class Upnp {
    private Upnp() {}

    private record Gateway(String controlUrl, String serviceType, String localIp) {}

    private static volatile Gateway gateway;

    /** Opens the port and returns the public IP, or null if the router does not allow it. */
    public static String open(int port, String description) {
        try {
            Gateway gw = discover();
            if (gw == null) return null;
            gateway = gw;
            String body = "<NewRemoteHost></NewRemoteHost>"
                    + "<NewExternalPort>" + port + "</NewExternalPort>"
                    + "<NewProtocol>TCP</NewProtocol>"
                    + "<NewInternalPort>" + port + "</NewInternalPort>"
                    + "<NewInternalClient>" + gw.localIp + "</NewInternalClient>"
                    + "<NewEnabled>1</NewEnabled>"
                    + "<NewPortMappingDescription>" + description + "</NewPortMappingDescription>"
                    + "<NewLeaseDuration>0</NewLeaseDuration>";
            String result = soap(gw, "AddPortMapping", body);
            if (result == null) return null;
            String ipResponse = soap(gw, "GetExternalIPAddress", "");
            if (ipResponse == null) return null;
            Matcher m = Pattern.compile("<NewExternalIPAddress>([^<]+)</NewExternalIPAddress>").matcher(ipResponse);
            if (!m.find()) return null;
            String ip = m.group(1).trim();
            // Carrier-grade NAT / private ranges are not reachable from outside.
            InetAddress addr = InetAddress.getByName(ip);
            byte[] b = addr.getAddress();
            boolean cgnat = b.length == 4 && (b[0] & 0xFF) == 100 && (b[1] & 0xC0) == 64;
            if (addr.isSiteLocalAddress() || addr.isAnyLocalAddress() || addr.isLoopbackAddress() || cgnat) {
                return null;
            }
            return ip;
        } catch (Exception e) {
            return null;
        }
    }

    public static void close(int port) {
        Gateway gw = gateway;
        if (gw == null) return;
        try {
            soap(gw, "DeletePortMapping", "<NewRemoteHost></NewRemoteHost><NewExternalPort>" + port
                    + "</NewExternalPort><NewProtocol>TCP</NewProtocol>");
        } catch (Exception ignored) {
        }
    }

    private static Gateway discover() throws Exception {
        String[] searchTargets = {
                "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
                "urn:schemas-upnp-org:device:InternetGatewayDevice:2",
                "urn:schemas-upnp-org:service:WANIPConnection:1",
                "urn:schemas-upnp-org:service:WANPPPConnection:1"
        };
        List<String> locations = new ArrayList<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(1500);
            InetAddress group = InetAddress.getByName("239.255.255.250");
            for (String st : searchTargets) {
                String msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nST: " + st
                        + "\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\n\r\n";
                byte[] data = msg.getBytes(StandardCharsets.US_ASCII);
                socket.send(new DatagramPacket(data, data.length, group, 1900));
            }
            long end = System.currentTimeMillis() + 3000;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < end) {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException e) {
                    break;
                }
                String response = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.US_ASCII);
                for (String line : response.split("\r\n")) {
                    if (line.toLowerCase(Locale.ROOT).startsWith("location:")) {
                        String loc = line.substring(9).trim();
                        if (!locations.contains(loc)) locations.add(loc);
                    }
                }
            }
        }
        for (String location : locations) {
            try {
                Gateway gw = readDescription(location);
                if (gw != null) return gw;
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static Gateway readDescription(String location) throws Exception {
        URL url = URI.create(location).toURL();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(2000);
        conn.setReadTimeout(3000);
        String xml;
        try (InputStream in = conn.getInputStream()) {
            xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Matcher services = Pattern.compile("<service>(.*?)</service>", Pattern.DOTALL).matcher(xml);
        while (services.find()) {
            String svc = services.group(1);
            String type = tag(svc, "serviceType");
            if (type == null) continue;
            if (!type.contains("WANIPConnection") && !type.contains("WANPPPConnection")) continue;
            String control = tag(svc, "controlURL");
            if (control == null) continue;
            String controlUrl = new URL(url, control).toString();
            String localIp;
            try (java.net.Socket s = new java.net.Socket()) {
                int port = url.getPort() == -1 ? 80 : url.getPort();
                s.connect(new java.net.InetSocketAddress(url.getHost(), port), 2000);
                localIp = s.getLocalAddress().getHostAddress();
            }
            return new Gateway(controlUrl, type.trim(), localIp);
        }
        return null;
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + name + ">\\s*(.*?)\\s*</" + name + ">", Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    private static String soap(Gateway gw, String action, String args) throws Exception {
        String envelope = "<?xml version=\"1.0\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
                + "<s:Body><u:" + action + " xmlns:u=\"" + gw.serviceType + "\">" + args + "</u:" + action + ">"
                + "</s:Body></s:Envelope>";
        HttpURLConnection conn = (HttpURLConnection) URI.create(gw.controlUrl).toURL().openConnection();
        conn.setConnectTimeout(2000);
        conn.setReadTimeout(4000);
        conn.setDoOutput(true);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"");
        conn.setRequestProperty("SOAPAction", "\"" + gw.serviceType + "#" + action + "\"");
        try (OutputStream os = conn.getOutputStream()) {
            os.write(envelope.getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        if (code != 200) return null;
        try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            in.transferTo(bos);
            return bos.toString(StandardCharsets.UTF_8);
        }
    }
}

//#endif