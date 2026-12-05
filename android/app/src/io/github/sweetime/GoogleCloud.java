package io.github.sweetime;

import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;

/**
 * Fetches conversion candidates from the Google CGI API for Japanese Input
 * (https://www.google.co.jp/ime/cgiapi.html) for a reading explicitly
 * submitted from the keyboard.
 */
final class GoogleCloud {
    private static final String ENDPOINT =
            "https://www.google.com/transliterate?langpair=ja-Hira%7Cja&text=";
    private static final int TIMEOUT_MS = 3000;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_CANDIDATES = 12;

    private GoogleCloud() {}

    /** Candidates joined with U+001E, as {@link SimejiCloud#lookup} returns them. */
    static String lookup(String reading) throws IOException, JSONException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("Lookup cancelled");
        // The trailing comma keeps the server from splitting the reading.
        URL url = new URL(ENDPOINT + URLEncoder.encode(reading + ",", StandardCharsets.UTF_8.name()));
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS * 2L;
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("Google request failed");
            }
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                for (int n; (n = in.read(buffer)) != -1; ) {
                    if (body.size() + n > MAX_RESPONSE_BYTES
                            || SystemClock.elapsedRealtime() >= deadline
                            || Thread.currentThread().isInterrupted()) {
                        throw new IOException("Google response limit exceeded");
                    }
                    body.write(buffer, 0, n);
                }
                return parse(reading, body.toString(StandardCharsets.UTF_8.name()));
            }
        } finally {
            connection.disconnect();
        }
    }

    /** The candidates of a response with exactly the one segment asked for. */
    private static String parse(String reading, String response) throws JSONException {
        JSONArray segments = new JSONArray(response);
        LinkedHashSet<String> words = new LinkedHashSet<>();
        if (segments.length() != 1) return "";
        JSONArray segment = segments.optJSONArray(0);
        if (segment == null || !reading.equals(segment.optString(0))) return "";
        JSONArray candidates = segment.optJSONArray(1);
        for (int i = 0; candidates != null && i < candidates.length()
                && words.size() < MAX_CANDIDATES; i++) {
            Object value = candidates.opt(i);
            if (!(value instanceof String)) continue;
            String word = (String) value;
            if (!word.trim().isEmpty() && word.length() <= 160
                    && word.codePoints().noneMatch(Character::isISOControl)) {
                words.add(word);
            }
        }
        return String.join("\u001e", words);
    }
}
