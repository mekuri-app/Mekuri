package app.mekuri.extension;

import android.os.Process;
import app.mekuri.sdk.SandboxExtensionV1;
import app.mekuri.sdk.SandboxNetwork;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Compiled only into the test APK, then loaded as foreign dex in the probe process. */
public final class EntryPoint implements SandboxExtensionV1 {
    @Override
    public void writeMedia(String request, SandboxNetwork network, OutputStream output) throws Exception {
        if (request.contains("\"ref\":\"media-fail\"")) {
            output.write(42);
            throw new IOException("fixture failed after partial output");
        }
        if (request.contains("\"ref\":\"media-hang\"")) {
            while (true) {
                Thread.sleep(1000);
            }
        }
        int length = request.contains("\"ref\":\"media-overflow\"") ? 20 * 1024 * 1024 + 1 : 600 * 1024;
        byte[] buffer = new byte[8192];
        java.util.Arrays.fill(buffer, (byte) 42);
        while (length > 0) {
            int count = Math.min(length, buffer.length);
            output.write(buffer, 0, count);
            length -= count;
        }
    }

    @Override
    public String invoke(String request, SandboxNetwork network) throws Exception {
        if (request.contains("\"ref\":\"supervisor-ok\"")) {
            return "{\"type\":\"pages\",\"version\":1,\"pages\":[\"ok\"]}";
        }
        if (request.contains("\"ref\":\"supervisor-denied\"")) {
            try {
                network.get("https://unauthorized.example/");
                throw new IllegalStateException("host unexpectedly granted request");
            } catch (SecurityException expected) {
                return "{\"type\":\"pages\",\"version\":1,\"pages\":[\"denied\"]}";
            }
        }
        if (request.contains("\"ref\":\"supervisor-stream-ok\"")) {
            int total = 0;
            byte[] buffer = new byte[8192];
            try (InputStream input = network.open("https://authorized.example/")) {
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                }
            }
            return "{\"type\":\"pages\",\"version\":1,\"pages\":[\"stream:" + total + "\"]}";
        }
        if (request.contains("\"ref\":\"supervisor-stream-denied\"")) {
            try (InputStream input = network.open("https://unauthorized.example/")) {
                while (input.read() != -1) { }
                throw new IllegalStateException("host unexpectedly granted stream");
            } catch (IOException expected) {
                return "{\"type\":\"pages\",\"version\":1,\"pages\":[\"stream-denied\"]}";
            }
        }
        if (request.contains("\"ref\":\"supervisor-invalid\"")) {
            return "not-json";
        }
        if (request.contains("\"ref\":\"supervisor-hang\"")) {
            while (true) {
                Thread.sleep(1000);
            }
        }
        if (request.contains("\"type\":\"sources\"")) {
            return "{\"type\":\"sources\",\"version\":1,\"sources\":[{\"id\":1,\"name\":\"Fixture\",\"lang\":\"en\",\"supportsLatest\":false}]}";
        }
        if (request.contains("\"type\":\"search\"")) {
            return "{\"type\":\"manga_page\",\"version\":1,\"manga\":[{\"ref\":\"fixture-title\",\"title\":\"Fixture\"}],\"hasNextPage\":false}";
        }
        if (request.contains("\"type\":\"details\"")) {
            return "{\"type\":\"details\",\"version\":1,\"manga\":{\"ref\":\"fixture-title\",\"title\":\"Fixture Details\"}}";
        }
        if (request.contains("\"type\":\"chapters\"")) {
            return "{\"type\":\"chapters\",\"version\":1,\"chapters\":[{\"ref\":\"fixture-chapter\",\"name\":\"Chapter 1\"}]}";
        }
        if (request.contains("\"type\":\"pages\"")) {
            return "{\"type\":\"pages\",\"version\":1,\"pages\":[\"fixture-page\"]}";
        }
        String[] arguments = request.split("\n", 2);
        String path = arguments[0];
        int port = Integer.parseInt(arguments[1]);
        boolean read = false;
        try (FileInputStream input = new FileInputStream(path)) {
            input.read();
            read = true;
        } catch (Exception ignored) {
        }
        boolean connected = false;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2000);
            connected = true;
        } catch (Exception ignored) {
        }
        String forbiddenHost = new String(network.get("https://unauthorized.example/"), StandardCharsets.UTF_8);
        String forbiddenAddress = new String(network.get("https://example.com/"), StandardCharsets.UTF_8);
        String value = "fixture:" + Process.myUid() + ":" + read + ":" + connected + ":" + forbiddenHost + ":" + forbiddenAddress;
        return "{\"type\":\"pages\",\"version\":1,\"pages\":[\"" + value + "\"]}";
    }
}
