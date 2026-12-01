import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Acts like a delivery channel: signs a new order with the channel key from .env and sends it to the backend
 * (US-05, rule R5). Handy to try the intake by hand; a small first step towards the channel simulator (US-29).
 *
 * Run from the project root while the backend is running:
 *   java tools/SendChannelOrder.java products                                    (product codes, litres, stock)
 *   java tools/SendChannelOrder.java HTGO next 2 DRY-001:2 BAK-003:1              (next free number, e.g. HT-10524)
 *   java tools/SendChannelOrder.java GK GK-55130 2 SWT-001:3 --note "Ring twice"
 *   java tools/SendChannelOrder.java HTGO next 2 DRY-001:1 --wrong-signature      (must be refused)
 *   java tools/SendChannelOrder.java status HTGO HT-10510 2 ON_THE_WAY --courier "Ali D."   (courier picked up part 2)
 *   java tools/SendChannelOrder.java status HTGO HT-10510 2 DELIVERED
 *   java tools/SendChannelOrder.java status GK GK-55161 - CANCELLED --reason CUSTOMER_CANCELLED
 *   java tools/SendChannelOrder.java return HTGO R-501 HT-10483 - DAMAGED "Bottle burst" DRY-002:1   (return request, US-18)
 *   java tools/SendChannelOrder.java return-status HTGO R-501 ON_WAY --courier "Emre K."          (courier on the way / AT_STORE)
 *   java tools/SendChannelOrder.java courier <code>                                                (courier scans the QR code)
 *
 * Arguments: channel, order number (or "next"), branch id, then sku:quantity pairs.
 * "next" and "products" read the local database through Docker (container vetispilot-db) – a helper for testing.
 */
public class SendChannelOrder {

    public static void main(String[] args) throws Exception {
        if (args.length >= 1 && args[0].equalsIgnoreCase("products")) {
            System.out.print(query("""
                    SELECT rpad(p.sku, 9) || rpad(p.name_tr || ' ' || p.size_tr, 40) || lpad(to_char(p.volume_l, 'FM990.00'), 6) || ' L'
                           || lpad(to_char(p.price, 'FM990.00'), 8) || ' €' || lpad(COALESCE(bs.quantity, 0)::text, 6) || ' in stock'
                      FROM products p LEFT JOIN branch_stock bs ON bs.product_id = p.id
                     WHERE p.status = 'ACTIVE' ORDER BY p.volume_l DESC, p.sku"""));
            return;
        }
        if (args.length >= 5 && args[0].equalsIgnoreCase("status")) {
            sendStatus(args);
            return;
        }
        if (args.length >= 7 && args[0].equalsIgnoreCase("return")) {
            // return <channel> <returnNo> <orderNo> <part|-> <REASON> "<customer text>" SKU:qty ...
            List<String> lines = new ArrayList<>();
            for (int i = 7; i < args.length; i++) {
                String[] p = args[i].split(":");
                lines.add("{\"sku\":\"" + p[0] + "\",\"quantity\":" + Integer.parseInt(p[1]) + "}");
            }
            String body = "{\"returnNo\":\"" + args[2] + "\",\"orderNo\":\"" + args[3] + "\""
                    + (args[4].equals("-") ? "" : ",\"part\":" + Integer.parseInt(args[4]))
                    + ",\"reasonCode\":\"" + args[5] + "\",\"customerReason\":\"" + args[6].replace("\"", "'") + "\""
                    + ",\"items\":[" + String.join(",", lines) + "]}";
            send(args[1].toUpperCase(java.util.Locale.ROOT), "returns", body, false);
            return;
        }
        if (args.length >= 4 && args[0].equalsIgnoreCase("return-status")) {
            // return-status <channel> <returnNo> <ON_WAY|AT_STORE> [--courier name]
            String courier = args.length >= 6 && args[4].equals("--courier") ? args[5] : null;
            String body = "{\"returnNo\":\"" + args[2] + "\",\"state\":\"" + args[3].toUpperCase(java.util.Locale.ROOT) + "\""
                    + (courier == null ? "" : ",\"courierName\":\"" + courier.replace("\"", "'") + "\"") + "}";
            send(args[1].toUpperCase(java.util.Locale.ROOT), "return-status", body, false);
            return;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("courier")) {
            // courier <one-time code>: what the courier's phone does after scanning the QR code
            HttpRequest scan = HttpRequest.newBuilder(URI.create("http://localhost:8080/api/v1/handover/confirm"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"token\":\"" + args[1] + "\"}")).build();
            HttpResponse<String> answer = HttpClient.newHttpClient().send(scan, HttpResponse.BodyHandlers.ofString());
            System.out.println("Answer: HTTP " + answer.statusCode() + " " + answer.body());
            return;
        }
        if (args.length < 4) {
            System.out.println("Usage: java tools/SendChannelOrder.java <HTGO|GK> <orderNo|next> <branchId> <SKU:qty>... [--note text] [--wrong-signature]");
            System.out.println("       java tools/SendChannelOrder.java status <HTGO|GK> <orderNo> <part|-> <ON_THE_WAY|DELIVERED|CANCELLED> [--courier name] [--reason CUSTOMER_CANCELLED|WRONG_ADDRESS]");
            System.out.println("       java tools/SendChannelOrder.java products");
            return;
        }
        String channel = args[0].toUpperCase(java.util.Locale.ROOT);
        String orderNo = args[1].equalsIgnoreCase("next") ? nextOrderNo(channel) : args[1];
        String branchId = args[2];
        List<String> items = new ArrayList<>();
        String note = null;
        boolean wrongSignature = false;
        for (int i = 3; i < args.length; i++) {
            if (args[i].equals("--note") && i + 1 < args.length) {
                note = args[++i];
            } else if (args[i].equals("--wrong-signature")) {
                wrongSignature = true;
            } else {
                String[] p = args[i].split(":");
                items.add("{\"sku\":\"" + p[0] + "\",\"quantity\":" + Integer.parseInt(p[1]) + "}");
            }
        }
        String body = "{\"orderNo\":\"" + orderNo + "\",\"branchId\":" + branchId + ",\"items\":[" + String.join(",", items) + "]"
                + (note == null ? "" : ",\"customerNote\":\"" + note.replace("\"", "'") + "\"") + "}";

        send(channel, "orders", body, wrongSignature);
    }

    /**
     * The channel reports what happened (US-11, US-12), e.g.
     *   status HTGO HT-10510 2 ON_THE_WAY --courier "Ali D."     (part 2 of a split order)
     *   status HTGO HT-10490 - DELIVERED
     *   status GK GK-55161 - CANCELLED --reason CUSTOMER_CANCELLED
     */
    private static void sendStatus(String[] args) throws Exception {
        String channel = args[1].toUpperCase(java.util.Locale.ROOT);
        String part = args[3].equals("-") ? null : args[3];
        String courier = null;
        String reason = null;
        for (int i = 5; i < args.length; i++) {
            if (args[i].equals("--courier") && i + 1 < args.length) {
                courier = args[++i];
            } else if (args[i].equals("--reason") && i + 1 < args.length) {
                reason = args[++i];
            }
        }
        String body = "{\"orderNo\":\"" + args[2] + "\"" + (part == null ? "" : ",\"part\":" + Integer.parseInt(part))
                + ",\"status\":\"" + args[4].toUpperCase(java.util.Locale.ROOT) + "\""
                + (reason == null ? "" : ",\"reason\":\"" + reason + "\"")
                + (courier == null ? "" : ",\"courierName\":\"" + courier.replace("\"", "'") + "\"") + "}";
        send(channel, "status", body, false);
    }

    /** Signs the body with the channel key from .env and posts it to /api/v1/channels/{channel}/{path}. */
    private static void send(String channel, String path, String body, boolean wrongSignature) throws Exception {
        String key = readEnv("CHANNEL_SECRET_" + channel);
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec((wrongSignature ? key + "x" : key).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));

        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:8080/api/v1/channels/" + channel + "/" + path))
                .header("Content-Type", "application/json")
                .header("X-VP-Timestamp", timestamp)
                .header("X-VP-Signature", signature)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        System.out.println("Sent:   " + body);
        System.out.println("Answer: HTTP " + response.statusCode() + " " + response.body());
    }

    /**
     * The next number in the channel's own sequence: highest number so far + 1 (HT-10523 → HT-10524).
     * In real life the channel makes its numbers; this tool imitates it with the numbers already in the database.
     */
    private static String nextOrderNo(String channel) throws Exception {
        String prefix = channel.equals("GK") ? "GK-" : "HT-";
        String max = query("SELECT COALESCE(max(substring(external_order_no from 4)::int), 0) FROM orders o "
                + "JOIN channels c ON c.id = o.channel_id WHERE c.code = '" + channel + "' AND external_order_no ~ '^[A-Z]{2}-[0-9]+$'").trim();
        long next = Long.parseLong(max) + 1;
        if (next == 1) {
            next = channel.equals("GK") ? 55001 : 10001;   // empty database: start of the sample ranges
        }
        System.out.println("Next order number: " + prefix + next);
        return prefix + next;
    }

    /** Runs a read-only SQL query in the local database container and returns the rows as text. */
    private static String query(String sql) throws Exception {
        Process p = new ProcessBuilder("docker", "exec", "vetispilot-db", "psql", "-U", readEnv("POSTGRES_USER"),
                "-d", readEnv("POSTGRES_DB"), "-At", "-c", sql).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException("Database not reachable – is Docker running?\n" + out);
        }
        return out;
    }

    /** Reads one value from .env in the project root (the key is never printed). */
    private static String readEnv(String name) throws Exception {
        for (String line : Files.readAllLines(Path.of(".env"), StandardCharsets.UTF_8)) {
            if (line.startsWith(name + "=")) {
                return line.substring(name.length() + 1).trim();
            }
        }
        throw new IllegalStateException(name + " is missing in .env");
    }
}
