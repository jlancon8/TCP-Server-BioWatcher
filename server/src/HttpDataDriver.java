/*
 * HttpDataDriver.java
 *
 * access to the data through the node api (http + json).
 * every api answer looks like {"error": 0, "data": ...}: error is 0 when everything
 */

import org.bson.Document;

import java.net.*;
import java.net.http.*;
import java.net.http.HttpResponse.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;


public class HttpDataDriver implements DataDriver {

    // an api call must never block the server threads for long (the methods are synchronized)
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    private HttpClient client;
    private String apiURL;
    private String serviceSecret;

    public HttpDataDriver(String apiURL) {
        this.apiURL = apiURL;
        client = HttpClient.newHttpClient();
        this.serviceSecret = System.getenv("BIOWATCHER_API_KEY");
    }

    public boolean init() {
        return true;
    }

    private String checkError(Document answer) {
        int error = answer.getInteger("error");
        if (error != 0) {
            return "ERR " + answer.getString("data");
        }
        return null;
    }

    private Document postRequest(String route, String payload) {
        return jsonRequest("POST", route, payload);
    }

    // send a json body with the given http method and return the parsed api answer
    private Document jsonRequest(String method, String route, String payload) {

        if (serviceSecret == null || serviceSecret.isBlank()) {
            System.err.println("BIOWATCHER_API_KEY is not configured");
            return null;
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(this.apiURL + route))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("X-API-KEY", serviceSecret)
                .method(method, HttpRequest.BodyPublishers.ofString(payload))
                .build();

        try {
            HttpResponse<String> response =
                    client.send(request, BodyHandlers.ofString());

            System.out.println(response.body());

            return Document.parse(response.body());

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;

        } catch (IOException | org.bson.json.JsonParseException e) {
            return null;
        }
    }

    private Document getRequest(String route) {

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(apiURL + route))
                .timeout(REQUEST_TIMEOUT)
                .GET();

        // same service key as the post requests
        if (serviceSecret != null && !serviceSecret.isBlank()) {
            builder.header("X-API-KEY", serviceSecret);
        }

        try {
            HttpResponse<String> response =
                    client.send(builder.build(), BodyHandlers.ofString());

            System.out.println(response.body());

            return Document.parse(response.body());

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;

        } catch (IOException | org.bson.json.JsonParseException e) {
            // api unreachable, timeout, or an answer that is not json (proxy error page...)
            return null;
        }
    }

    public synchronized String autoRegisterModule(String uc, List<String> chipsets, double longitude, double latitude) {

        String payload = "{\"uc\": \"" + uc + "\", \"chipsets\": [";

        for (int i = 0; i < chipsets.size(); i++) {
            if (i > 0) payload += ",";
            payload += "\"" + chipsets.get(i) + "\"";
        }

        payload += "], \"position\": {";
        payload += "\"type\": \"Point\",";
        payload += "\"coordinates\": [" + longitude + "," + latitude + "]";
        payload += "}}";

        Document doc = postRequest("/modules/register", payload);

        if (doc == null) {
            return "ERR cannot join the API";
        }

        String err = checkError(doc);
        if (err != null) return err;

        Document data = (Document) doc.get("data");

        String name = data.getString("name");
        String shortName = data.getString("shortName");
        String key = data.getString("key");

        return "OK " + name + "," + shortName + "," + key;
    }

    public synchronized String saveMeasure(String type, String date, String value, String moduleKey) {
        System.out.println("saveMeasure: type=" + type + ", date=" + date + ", value=" + value + ", moduleKey=" + moduleKey);
        String payload = "{\"type\": \"" + type + "\", \"date\": \"" + date + "\", \"value\": \"" + value + "\", \"moduleKey\": \"" + moduleKey + "\"}";
        return sendMeasure(payload);
    }

    public synchronized String saveAnalysis(String type, String date, String value) {

        String payload = "{\"type\": \"" + type + "\", \"date\": \"" + date + "\", \"value\": \"" + value + "\"}";
        return sendMeasure(payload);
    }

    private String sendMeasure(String payload) {
        Document doc = postRequest("/measures", payload);
        if (doc == null) {
            return "ERR cannot join the API";
        }
        String err = checkError(doc);
        if (err != null) return err;
        return "OK";
    }

    // get the send interval of a module, formatted like the firmware expects it
    public synchronized String getConfig(String moduleKey) {
        String key = URLEncoder.encode(moduleKey, StandardCharsets.UTF_8);
        Document doc = getRequest("/modules/config?key=" + key);
        if (doc == null) {
            return "ERR cannot join the API";
        }

        // an unknown key must give exactly "ERR invalid module key": the firmware
        // registers the module again only on this message
        String err = checkError(doc);
        if (err != null) return err;

        Document data = (Document) doc.get("data");
        Object interval = (data == null) ? null : data.get("sendInterval");

        if (!(interval instanceof Number)) {
            return "ERR invalid configuration";
        }

        // the firmware expects exactly "OK interval:<seconds>"
        return "OK interval:" + ((Number) interval).intValue();
    }

    // set the status of a module ("online" or "offline") and refresh its last seen date
    // a failure is only logged: it must never break the connection of the module
    @Override
    public synchronized void setModuleStatus(String moduleKey, String status) {
        String payload = "{\"moduleKey\": \"" + moduleKey + "\", \"status\": \"" + status + "\"}";

        Document doc = jsonRequest("PATCH", "/modules/status", payload);

        if (doc == null) {
            System.err.println("cannot update module status: cannot join the API");
            return;
        }

        String err = checkError(doc);
        if (err != null) {
            System.err.println("cannot update module status: " + err);
        }
    }

    @Override
    public synchronized void createModuleOfflineAlert(String moduleKey) {
        String payload = "{\"moduleKey\":\"" + moduleKey + "\"}";

        Document doc = jsonRequest("POST", "/alerts/offline-alert", payload);

        if (doc == null) {
            System.err.println("cannot create module offline alert: cannot join the API");
            return;
        }

        String err = checkError(doc);
        if (err != null) {
            System.err.println("cannot create module offline alert: " + err);
        }
    }
}