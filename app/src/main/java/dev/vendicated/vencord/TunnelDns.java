package dev.vendicated.vencord;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

// The system resolver (netd) runs outside the per-app VPN, so its plain UDP
// queries for blocked domains get dropped by DPI and retry for ~15s. Sending
// the query from the app goes through the tunnel (and ciadpi's UDP desync),
// which is the same path Chromium's own resolver uses successfully.
final class TunnelDns {
    private static final ConcurrentHashMap<String, InetAddress> CACHE = new ConcurrentHashMap<>();

    private TunnelDns() {
    }

    static InetAddress resolve(String host, String server) throws IOException {
        InetAddress cached = CACHE.get(host);
        if (cached != null) return cached;

        InetAddress resolved = query(host, server);
        CACHE.put(host, resolved);
        return resolved;
    }

    private static InetAddress query(String host, String server) throws IOException {
        int id = ThreadLocalRandom.current().nextInt(0xFFFF);
        byte[] query = buildQuery(host, id);
        InetAddress serverAddress = InetAddress.getByName(server);

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(2000);
            DatagramPacket request = new DatagramPacket(query, query.length, serverAddress, 53);
            byte[] buf = new byte[1500];
            DatagramPacket response = new DatagramPacket(buf, buf.length);

            for (int attempt = 0; ; attempt++) {
                socket.send(request);
                try {
                    socket.receive(response);
                    break;
                } catch (SocketTimeoutException ex) {
                    if (attempt >= 2) throw ex;
                }
            }

            InetAddress address = parseAnswer(buf, response.getLength(), id);
            if (address == null) throw new IOException("No A record for " + host);
            return address;
        }
    }

    private static byte[] buildQuery(String host, int id) {
        String[] labels = host.split("\\.");
        int length = 12 + 1 + 4; // header + root label + QTYPE/QCLASS
        for (String label : labels) length += 1 + label.length();
        byte[] query = new byte[length];

        query[0] = (byte) (id >> 8);
        query[1] = (byte) id;
        query[2] = 0x01; // recursion desired
        query[5] = 1;    // one question

        int pos = 12;
        for (String label : labels) {
            byte[] raw = label.getBytes(StandardCharsets.US_ASCII);
            query[pos++] = (byte) raw.length;
            System.arraycopy(raw, 0, query, pos, raw.length);
            pos += raw.length;
        }
        query[pos++] = 0;
        query[pos++] = 0;
        query[pos++] = 1; // A
        query[pos++] = 0;
        query[pos] = 1;   // IN
        return query;
    }

    private static InetAddress parseAnswer(byte[] buf, int length, int id) throws IOException {
        if (length < 12) return null;
        if (((buf[0] & 0xFF) << 8 | (buf[1] & 0xFF)) != id) return null;
        int answers = (buf[6] & 0xFF) << 8 | (buf[7] & 0xFF);
        if (answers == 0) return null;

        int pos = 12;
        while (pos < length && buf[pos] != 0) pos += 1 + (buf[pos] & 0xFF);
        pos += 5; // root label + QTYPE + QCLASS

        for (int i = 0; i < answers && pos + 10 <= length; i++) {
            if ((buf[pos] & 0xC0) == 0xC0) {
                pos += 2;
            } else {
                while (pos < length && buf[pos] != 0) pos += 1 + (buf[pos] & 0xFF);
                pos += 1;
            }
            int type = (buf[pos] & 0xFF) << 8 | (buf[pos + 1] & 0xFF);
            int rdLength = (buf[pos + 8] & 0xFF) << 8 | (buf[pos + 9] & 0xFF);
            pos += 10;
            if (type == 1 && rdLength == 4 && pos + 4 <= length) {
                byte[] ip = new byte[4];
                System.arraycopy(buf, pos, ip, 0, 4);
                return InetAddress.getByAddress(ip);
            }
            pos += rdLength;
        }
        return null;
    }
}
