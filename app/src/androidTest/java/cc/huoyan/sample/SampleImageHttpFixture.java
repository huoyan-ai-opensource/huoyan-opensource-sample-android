package cc.huoyan.sample;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 仅通过随机回环端口提供测试生成的小图，不请求真实 SDK 或外部图片地址。
 */
final class SampleImageHttpFixture implements AutoCloseable {
    final Map<String, AtomicInteger> requests = new ConcurrentHashMap<>();
    private final Map<String, byte[]> images = new ConcurrentHashMap<>();
    private final Map<String, Gate> gates = new ConcurrentHashMap<>();
    private final List<Socket> clients = new CopyOnWriteArrayList<>();
    private final ExecutorService responses = Executors.newCachedThreadPool();
    private final ServerSocket server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
    private final Thread accept;

    SampleImageHttpFixture() throws Exception {
        accept = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    clients.add(socket);
                    responses.execute(() -> respond(socket));
                } catch (Exception failure) {
                    if (!server.isClosed())
                        throw new AssertionError("回环小图服务接收失败", failure);
                }
            }
        }, "sample-image-http");
        accept.start();
    }

    String image(String path, byte[] bytes) {
        images.put(path, bytes.clone());
        return "http://127.0.0.1:" + server.getLocalPort() + path;
    }

    Gate hold(String path) {
        Gate gate = new Gate();
        gates.put(path, gate);
        return gate;
    }

    int count(String path) {
        AtomicInteger count = requests.get(path);
        return count == null ? 0 : count.get();
    }

    private void respond(Socket socket) {
        try (Socket client = socket) {
            client.setSoTimeout(5000);
            BufferedReader input = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
            String first = input.readLine();
            if (first == null) return;
            String[] request = first.split(" ");
            if (request.length < 2) return;
            String path = request[1];
            for (String line; (line = input.readLine()) != null && !line.isEmpty(); ) {
            }
            requests.computeIfAbsent(path, ignored -> new AtomicInteger()).incrementAndGet();
            Gate gate = gates.get(path);
            if (gate != null) {
                gate.entered.countDown();
                if (!gate.release.await(8, TimeUnit.SECONDS)) return;
            }
            byte[] bytes = images.get(path);
            boolean available = bytes != null;
            if (!available) bytes = new byte[0];
            OutputStream output = client.getOutputStream();
            String header = "HTTP/1.1 " + (available ? "200 OK" : "404 Not Found")
                    + "\r\nContent-Type: image/png\r\nContent-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n";
            output.write(header.getBytes(StandardCharsets.US_ASCII));
            output.write(bytes);
            output.flush();
        } catch (Exception ignored) {
            // 列表复用取消下载时允许客户端主动断开；不得把取消当作图片成功。
        } finally {
            clients.remove(socket);
        }
    }

    @Override
    public void close() throws Exception {
        for (Gate gate : gates.values()) gate.release.countDown();
        server.close();
        for (Socket socket : clients) socket.close();
        accept.join(2000);
        responses.shutdownNow();
        if (!responses.awaitTermination(3, TimeUnit.SECONDS))
            throw new AssertionError("回环小图响应线程未结束");
    }

    static final class Gate {
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
    }
}
