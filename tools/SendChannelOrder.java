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
 *   java tools/SendChannelOrder.java HTGO HT-10490 2 DRY-001:2 BAK-003:1
 *   java tools/SendChannelOrder.java GK GK-55130 2 SWT-001:3 --note "Ring twice"
 *   java tools/SendChannelOrder.java HTGO HT-10491 2 DRY-001:1 --wrong-signature      (must be refused)
 *
 * Arguments: channel, order number, branch id, then sku:quantity pairs.
 */
public class SendChannelOrder {

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            System.out.println("Usage: java tools/SendChannelOrder.java <HTGO|GK> <orderNo> <branchId> <SKU:qty>... [--note text] [--wrong-signature]");
            return;
        }
        String channel = args[0].toUpperCase(java.util.Locale.ROOT);
        String orderNo = args[1];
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

        String key = readEnv("CHANNEL_SECRET_" + channel);
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec((wrongSignature ? key + "x" : key).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));

        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:8080/api/v1/channels/" + channel + "/orders"))
                .header("Content-Type", "application/json")
                .header("X-VP-Timestamp", timestamp)
                .header("X-VP-Signature", signature)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        System.out.println("Sent:   " + body);
        System.out.println("Answer: HTTP " + response.statusCode() + " " + response.body());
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
