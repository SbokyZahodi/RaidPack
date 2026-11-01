package dev.projecty.launcher;

import com.google.gson.*;
import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.net.httpserver.HttpServer;
import java.awt.Desktop;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

public final class Auth {
    public record Account(String name, String uuid, String accessToken, String xuid, long expiresAt) {
        @Override public String toString() { return "Account[" + name + "]"; }
    }
    private record Stored(String refreshToken, String uuid, String name) { }
    private static final String SCOPE = "XboxLive.signin offline_access";
    private final String clientId;
    private final Path tokenFile = Settings.location().resolveSibling("account.dpapi");
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NEVER).build();
    public Auth(String clientId) { this.clientId = clientId; }
    public boolean hasSession() { return Files.isRegularFile(tokenFile); }
    private void configured() throws IOException {
        if (clientId == null || !clientId.matches("[a-fA-F0-9-]{36}")) throw new IOException("Издатель ещё не подключил приложение Microsoft. Нужен собственный client ID с доступом к Minecraft Services");
    }
    public Account login() throws Exception {
        configured();
        String state = random(), verifier = random();
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String redirect = "http://localhost:" + server.getAddress().getPort() + "/callback";
        CompletableFuture<String> code = new CompletableFuture<>();
        server.createContext("/callback", exchange -> {
            Map<String, String> query = query(exchange.getRequestURI().getRawQuery());
            boolean valid = exchange.getRequestMethod().equals("GET") && exchange.getRequestURI().getPath().equals("/callback")
                    && MessageDigest.isEqual(state.getBytes(StandardCharsets.US_ASCII), query.getOrDefault("state", "").getBytes(StandardCharsets.US_ASCII));
            byte[] reply = (valid ? "You can return to Project Y Launcher." : "Invalid login callback.").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            exchange.sendResponseHeaders(valid ? 200 : 400, reply.length);
            try (var out = exchange.getResponseBody()) { out.write(reply); }
            if (valid) {
                if (query.containsKey("code")) code.complete(query.get("code"));
                else code.completeExceptionally(new IOException("Вход отменён или отклонён Microsoft"));
            }
        });
        server.start();
        try {
            URI url = URI.create("https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize?" + form(Map.of(
                    "client_id", clientId, "response_type", "code", "redirect_uri", redirect, "scope", SCOPE,
                    "state", state, "code_challenge", challenge, "code_challenge_method", "S256", "prompt", "select_account")));
            if (!Desktop.isDesktopSupported()) throw new IOException("Не удалось открыть системный браузер");
            Desktop.getDesktop().browse(url);
            JsonObject token = token(Map.of("client_id", clientId, "grant_type", "authorization_code", "code", code.get(5, TimeUnit.MINUTES),
                    "redirect_uri", redirect, "code_verifier", verifier, "scope", SCOPE));
            return complete(token, null);
        } catch (TimeoutException e) { throw new IOException("Время входа истекло. Повторите вход"); }
        finally { server.stop(0); }
    }
    public Account refresh() throws Exception {
        configured();
        if (!hasSession()) throw new IOException("Войдите в Microsoft перед запуском");
        Stored previous;
        try { previous = Json.GSON.fromJson(new String(Crypt32Util.cryptUnprotectData(Files.readAllBytes(tokenFile)), StandardCharsets.UTF_8), Stored.class); }
        catch (RuntimeException e) { throw new IOException("Не удалось прочитать сессию Windows. Выполните вход заново"); }
        return complete(token(Map.of("client_id", clientId, "grant_type", "refresh_token", "refresh_token", previous.refreshToken, "scope", SCOPE)), previous);
    }
    public void logout() throws IOException { Files.deleteIfExists(tokenFile); }
    private Account complete(JsonObject token, Stored previous) throws Exception {
        String refresh = token.has("refresh_token") ? token.get("refresh_token").getAsString() : previous == null ? null : previous.refreshToken;
        if (refresh == null) throw new IOException("Microsoft не выдал refresh token");
        // Persist a rotated refresh token even if a later Minecraft service is temporarily unavailable.
        store(new Stored(refresh, previous == null ? "" : previous.uuid, previous == null ? "" : previous.name));
        JsonObject user = post("https://user.auth.xboxlive.com/user/authenticate", Map.of("Properties", Map.of(
                "AuthMethod", "RPS", "SiteName", "user.auth.xboxlive.com", "RpsTicket", "d=" + token.get("access_token").getAsString()),
                "RelyingParty", "http://auth.xboxlive.com", "TokenType", "JWT"));
        JsonObject xsts = post("https://xsts.auth.xboxlive.com/xsts/authorize", Map.of("Properties", Map.of(
                "SandboxId", "RETAIL", "UserTokens", List.of(user.get("Token").getAsString())), "RelyingParty", "rp://api.minecraftservices.com/", "TokenType", "JWT"));
        JsonObject identity = xsts.getAsJsonObject("DisplayClaims").getAsJsonArray("xui").get(0).getAsJsonObject();
        String uhs = identity.get("uhs").getAsString();
        JsonObject minecraft = post("https://api.minecraftservices.com/authentication/login_with_xbox",
                Map.of("identityToken", "XBL3.0 x=" + uhs + ";" + xsts.get("Token").getAsString()));
        String access = minecraft.get("access_token").getAsString();
        JsonObject entitlement = request(HttpRequest.newBuilder(URI.create("https://api.minecraftservices.com/entitlements/license?requestId=" + UUID.randomUUID()))
                .header("Authorization", "Bearer " + access).GET());
        requireJavaEntitlement(entitlement);
        JsonObject profile = request(HttpRequest.newBuilder(URI.create("https://api.minecraftservices.com/minecraft/profile"))
                .header("Authorization", "Bearer " + access).GET());
        if (!profile.has("id") || !profile.has("name")) throw new IOException("У аккаунта нет профиля Minecraft Java Edition");
        String uuid = profile.get("id").getAsString(), name = profile.get("name").getAsString();
        if (!uuid.matches("[a-fA-F0-9]{32}") || !name.matches("[A-Za-z0-9_]{1,16}")) throw new IOException("Некорректный Minecraft-профиль");
        if (previous != null && !previous.uuid.isEmpty() && !previous.uuid.equals(uuid)) throw new IOException("Microsoft вернул другой UUID. Выйдите из аккаунта и войдите заново");
        store(new Stored(refresh, uuid, name));
        return new Account(name, uuid, access, identity.has("xid") ? identity.get("xid").getAsString() : "",
                Instant.now().getEpochSecond() + minecraft.get("expires_in").getAsLong());
    }
    private void store(Stored value) throws IOException {
        Secrets.write(tokenFile, Crypt32Util.cryptProtectData(Json.GSON.toJson(value).getBytes(StandardCharsets.UTF_8)));
    }
    static void requireJavaEntitlement(JsonObject response) throws IOException {
        if (response.has("items") && response.get("items").isJsonArray()) for (JsonElement item : response.getAsJsonArray("items")) {
            if (item.isJsonObject() && item.getAsJsonObject().has("name")
                    && Set.of("game_minecraft", "product_minecraft").contains(item.getAsJsonObject().get("name").getAsString())) return;
        }
        throw new IOException("У аккаунта нет действующего доступа к Minecraft Java Edition");
    }
    private JsonObject token(Map<String, String> data) throws Exception {
        return request(HttpRequest.newBuilder(URI.create("https://login.microsoftonline.com/consumers/oauth2/v2.0/token"))
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form(data))));
    }
    private JsonObject post(String url, Object value) throws Exception {
        return request(HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json").header("x-xbl-contract-version", "1")
                .POST(HttpRequest.BodyPublishers.ofString(Json.GSON.toJson(value))));
    }
    private JsonObject request(HttpRequest.Builder request) throws Exception {
        var response = http.send(request.timeout(Duration.ofSeconds(45)).header("Accept", "application/json").build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            // Never include auth response bodies, URLs or exceptions carrying tokens in user logs.
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IOException(response.statusCode() == 404 ? "У аккаунта нет профиля Minecraft Java Edition" : "Сервис входа отклонил запрос (HTTP " + response.statusCode() + "). Проверьте аккаунт и доступ приложения к Minecraft Services");
            byte[] bytes = Net.readLimited(in, 2 * 1024 * 1024);
            return Minecraft.object(bytes);
        }
    }
    static String random() { byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes); return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    static String form(Map<String, String> values) { return values.entrySet().stream().map(e -> encode(e.getKey()) + "=" + encode(e.getValue())).collect(java.util.stream.Collectors.joining("&")); }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    static Map<String, String> query(String query) {
        Map<String, String> values = new HashMap<>();
        if (query != null) for (String entry : query.split("&")) { String[] pair = entry.split("=", 2); if (pair.length == 2) values.put(URLDecoder.decode(pair[0], StandardCharsets.UTF_8), URLDecoder.decode(pair[1], StandardCharsets.UTF_8)); }
        return values;
    }
}
