package dev.snip;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Opt in with mvn -Dtest=RunningStackIT test after starting Compose. */
class RunningStackIT {
    final String root = "http://127.0.0.1:8080/";
    final String workspace = UUID.randomUUID().toString().replace("-", "");
    final String alias = workspace.substring(0, 12);
    final HttpClient client = HttpClient.newHttpClient();
    final ObjectMapper mapper = new ObjectMapper();

    HttpResponse<String> request(String path, String body) throws Exception {
        var req = HttpRequest.newBuilder(URI.create(root + path))
                .timeout(java.time.Duration.ofSeconds(15))
                .header("X-Workspace", workspace);
        if (body != null) req.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        return client.send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void redirectAndTrack() throws Exception {
        String url = "https://example.com/docs?item=1";
        String body = mapper.writeValueAsString(Map.of("url",url,"alias",alias,"ttl",3600));
        assertEquals(200, request("",null).statusCode());
        assertEquals(201, request("api/links",body).statusCode());
        assertEquals(409, request("api/links",body).statusCode());
        for (int i=0; i<2; i++) {
            var response = request(alias,null);
            assertEquals(302,response.statusCode());
            assertEquals(url,response.headers().firstValue("Location").orElseThrow());
        }
        for (int i=0; i<15; i++) {
            var events = mapper.readTree(request("api/links",null).body());
            if (events.path(0).path("clicks").asInt()==2) return;
            Thread.sleep(200);
        }
        fail("Both redirects must be counted");
    }
}
