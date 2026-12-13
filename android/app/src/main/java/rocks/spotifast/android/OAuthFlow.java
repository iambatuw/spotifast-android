package rocks.spotifast.android;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** One-time Spotify playback authorization using the desktop client's PKCE flow. */
final class OAuthFlow {
    private static final String CLIENT_ID = "65b708073fc0480ea92a077233ca87bd";
    private static final String REDIRECT_URI = "http://127.0.0.1:8898/login";

    static final class Tokens {
        final String accessToken;
        final String refreshToken;

        Tokens(String accessToken, String refreshToken) {
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
        }
    }

    interface Callback {
        void complete(Tokens tokens, String error);
    }

    static void authorize(Activity activity, Callback callback) {
        try {
            ServerSocket listener = new ServerSocket(8898, 1, InetAddress.getByName("127.0.0.1"));
            listener.setSoTimeout(600_000);
            String verifier = randomToken(48);
            String state = randomToken(24);
            byte[] challengeBytes = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(challengeBytes);
            Uri authorization = Uri.parse("https://accounts.spotify.com/authorize")
                    .buildUpon()
                    .appendQueryParameter("client_id", CLIENT_ID)
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("redirect_uri", REDIRECT_URI)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .appendQueryParameter("code_challenge", challenge)
                    .appendQueryParameter("state", state)
                    .appendQueryParameter("scope", "streaming")
                    .appendQueryParameter("show_dialog", "true")
                    .build();
            Thread worker = new Thread(() -> {
                Tokens tokens = null;
                String error = null;
                try (ServerSocket server = listener; Socket browser = server.accept()) {
                    browser.setSoTimeout(5_000);
                    String request = new BufferedReader(new InputStreamReader(
                            browser.getInputStream(), StandardCharsets.US_ASCII)).readLine();
                    if (request == null || request.length() > 8192 || !request.startsWith("GET ")) {
                        throw new IllegalStateException("Invalid Spotify callback");
                    }
                    String target = request.split(" ", 3)[1];
                    Uri callbackUri = Uri.parse("http://127.0.0.1" + target);
                    String code = callbackUri.getQueryParameter("code");
                    if (!"/login".equals(callbackUri.getPath())
                            || !state.equals(callbackUri.getQueryParameter("state"))
                            || code == null || code.isEmpty()) {
                        throw new IllegalStateException("Spotify authorization was rejected");
                    }
                    byte[] page = "Spotify sign-in is complete. Return to Spotifast Android."
                            .getBytes(StandardCharsets.UTF_8);
                    String headers = "HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\n"
                            + "Content-Length: " + page.length + "\r\nConnection: close\r\n\r\n";
                    browser.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
                    browser.getOutputStream().write(page);
                    tokens = exchange(code, verifier);
                } catch (Exception exception) {
                    error = exception.getMessage() == null
                            ? "Spotify authorization failed" : exception.getMessage();
                }
                Tokens resultTokens = tokens;
                String resultError = error;
                activity.runOnUiThread(() -> callback.complete(resultTokens, resultError));
            }, "spotify-playback-auth");
            worker.start();
            activity.startActivity(new Intent(Intent.ACTION_VIEW, authorization));
        } catch (Exception exception) {
            callback.complete(null, "Could not start Spotify authorization");
        }
    }

    private static Tokens exchange(String code, String verifier) throws Exception {
        String body = "grant_type=authorization_code"
                + "&client_id=" + encode(CLIENT_ID)
                + "&code=" + encode(code)
                + "&redirect_uri=" + encode(REDIRECT_URI)
                + "&code_verifier=" + encode(verifier);
        return requestToken(body, null);
    }

    static Tokens refresh(String refreshToken) throws Exception {
        String body = "grant_type=refresh_token"
                + "&client_id=" + encode(CLIENT_ID)
                + "&refresh_token=" + encode(refreshToken);
        return requestToken(body, refreshToken);
    }

    private static Tokens requestToken(String body, String previousRefreshToken) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)
                new URL("https://accounts.spotify.com/api/token").openConnection();
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(10_000);
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }
            if (connection.getResponseCode() != 200) {
                throw new IllegalStateException("Spotify rejected the playback token request");
            }
            try (InputStream input = connection.getInputStream()) {
                StringBuilder response = new StringBuilder();
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        input, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                    if (response.length() > 16_384) {
                        throw new IllegalStateException("Spotify token response is too large");
                    }
                }
                JSONObject payload = new JSONObject(response.toString());
                String token = payload.getString("access_token");
                if (token.isEmpty()) {
                    throw new IllegalStateException("Spotify returned no playback token");
                }
                String refreshToken = payload.optString("refresh_token", previousRefreshToken);
                return new Tokens(token, refreshToken);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static String encode(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static String randomToken(int bytes) {
        byte[] random = new byte[bytes];
        new SecureRandom().nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }
}
