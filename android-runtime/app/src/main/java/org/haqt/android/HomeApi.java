package org.haqt.android;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

final class HomeApi {
    private static final Pattern ENTITY = Pattern.compile("^[a-z0-9_]+\\.[a-z0-9_]+$");
    final String origin;
    private final String token;

    HomeApi(String origin, String token) {
        this.origin = normalizeOrigin(origin);
        if (token == null || token.length() < 12 || token.length() > 4096 || !token.matches("[a-zA-Z0-9._~+/=-]+"))
            throw new IllegalArgumentException("Enter a Home Assistant access token.");
        this.token = token;
    }

    static boolean entity(String s) { return s != null && s.length() <= 160 && ENTITY.matcher(s).matches(); }
    static String normalizeOrigin(String raw) {
        try {
            URI u = URI.create(raw.trim());
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null || u.getPort() > 65535 ||
                u.getPort() == 0 || u.getRawUserInfo() != null || u.getRawQuery() != null || u.getRawFragment() != null ||
                !(u.getRawPath() == null || u.getRawPath().isEmpty() || "/".equals(u.getRawPath())) ||
                !u.getRawAuthority().equalsIgnoreCase(u.getHost() + (u.getPort() < 0 ? "" : ":" + u.getPort())))
                throw new IllegalArgumentException();
            return "https://" + u.getRawAuthority();
        } catch (Exception e) { throw new IllegalArgumentException("Enter an HTTPS server origin such as https://ha.example.net:8443."); }
    }

    void verify() throws Exception { request("GET","/api/",null,16384); }
    JSONObject state(String entity) throws Exception {
        if (!entity(entity)) throw new IllegalArgumentException("Invalid entity.");
        return new JSONObject(request("GET","/api/states/"+entity,null,350000));
    }
    void service(String service, JSONObject input) throws Exception {
        if (!entity(service)) throw new IllegalArgumentException("Invalid service.");
        String[] s = service.split("\\.",2);
        request("POST","/api/services/"+s[0]+"/"+s[1],input,800000);
    }
    private String request(String method,String path,JSONObject input,int limit) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection)new URL(origin+path).openConnection();
        try {
            c.setConnectTimeout(6500); c.setReadTimeout(8500);
            c.setInstanceFollowRedirects(false); c.setUseCaches(false);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept","application/json");
            c.setRequestProperty("Authorization","Bearer "+token);
            if (input != null) {
                byte[] payload = input.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type","application/json");
                c.setFixedLengthStreamingMode(payload.length);
                try (java.io.OutputStream os = c.getOutputStream()) { os.write(payload); }
            }
            int status = c.getResponseCode();
            if (status < 200 || status > 299) {
                if (status == 401 || status == 403) throw new IOException("Home Assistant denied access. Check the token or account permissions.");
                if (status == 404) throw new IOException("Entity or service is unavailable.");
                if (status >= 300 && status < 400) throw new IOException("The server redirected this request. Enter its direct HTTPS origin.");
                throw new IOException("Home Assistant returned HTTP " + status + ".");
            }
            try(InputStream in = c.getInputStream()) { return new String(readBounded(in,limit), StandardCharsets.UTF_8); }
        } catch (javax.net.ssl.SSLException e) {
            throw new IOException("The server's TLS connection could not be verified.");
        } catch (java.net.SocketTimeoutException | java.net.UnknownHostException | java.net.ConnectException e) {
            throw new IOException("Could not reach Home Assistant. Check the endpoint and network.");
        } finally { c.disconnect(); }
    }
    static byte[] readBounded(InputStream in, int limit) throws IOException {
        byte[] bytes = new byte[8192]; int got, total=0;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while ((got=in.read(bytes))!=-1) {
            total+=got;
            if (total>limit) throw new IOException("Response exceeds the app's limit.");
            out.write(bytes,0,got);
        }
        return out.toByteArray();
    }
}
