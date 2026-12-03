package cc.huoyan.sample;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 仅监听随机回环端口的人脸协议桩，不调用真实 SDK、模型或人员底库。
 */
final class SampleFaceSdkStub extends WebSocketServer implements AutoCloseable {
    final List<String> commands = new CopyOnWriteArrayList<>();
    final List<Frame> frames = new CopyOnWriteArrayList<>();
    final Map<Long, Long> samples = new ConcurrentHashMap<>();
    final List<Exception> failures = new CopyOnWriteArrayList<>();
    final AtomicLong nextUid = new AtomicLong(9100);
    private final Map<String, JsonObject> pending = new ConcurrentHashMap<>();
    private final CountDownLatch ready = new CountDownLatch(1);
    volatile boolean faceCapability = true;
    volatile boolean modelReady = true;
    volatile boolean certificateValid = true;
    volatile boolean keyLost;
    volatile String state = "READY";
    volatile int faceCount = 1;
    volatile long identifyPersonId;
    volatile boolean matched = true;
    volatile String disconnectNextWrite;
    volatile Runnable beforeNextDetectReply;
    volatile Runnable beforeNextRegisterReply;
    volatile Runnable beforeIdentifyReply;

    SampleFaceSdkStub() throws Exception {
        super(new InetSocketAddress("127.0.0.1", 0), 1);
        start();
        if (!ready.await(5, TimeUnit.SECONDS) || getPort() <= 0 || !failures.isEmpty()) {
            stop(1000);
            throw new IllegalStateException("隔离人脸协议桩启动失败");
        }
    }

    String endpoint() {
        return "ws://127.0.0.1:" + getPort() + "/ws";
    }

    long count(String command) {
        long count = 0;
        for (String requested : commands) if (command.equals(requested)) count++;
        return count;
    }

    List<Long> userSamples(long personId) {
        List<Long> result = new ArrayList<>();
        for (Map.Entry<Long, Long> entry : new TreeMap<>(samples).entrySet())
            if (entry.getValue() == personId) result.add(entry.getKey());
        return result;
    }

    @Override
    public void onStart() {
        ready.countDown();
    }

    @Override
    public void onOpen(WebSocket socket, ClientHandshake request) {
    }

    @Override
    public void onClose(WebSocket socket, int code, String reason, boolean remote) {
    }

    @Override
    public void onError(WebSocket socket, Exception error) {
        failures.add(error);
        ready.countDown();
    }

    @Override
    public void onMessage(WebSocket socket, String text) {
        try {
            JsonObject request = JsonParser.parseString(text).getAsJsonObject();
            String command = request.get("cmd").getAsString();
            String id = request.get("requestId").getAsString();
            commands.add(command);
            JsonObject params = request.getAsJsonObject("params");
            JsonObject data = new JsonObject();
            switch (command) {
                case "getCapabilities":
                    data.addProperty("receipt_unified", true);
                    data.addProperty("sdk_version", "isolated-face-test");
                    data.addProperty("detect_face", faceCapability);
                    for (String capability : new String[]{"register", "identify", "forget", "user_query"})
                        data.addProperty(capability, true);
                    break;
                case "init":
                    break;
                case "getStatus":
                    data.addProperty("sdk_state", state);
                    data.addProperty("model_ready", modelReady);
                    data.addProperty("certificate_valid", certificateValid);
                    data.addProperty("key_lost", keyLost);
                    break;
                case "detectFace":
                case "register":
                case "identify":
                    pending.put(id, request);
                    return;
                case "userDetail":
                    JsonArray images = new JsonArray();
                    for (long uid : userSamples(params.get("person_id").getAsLong())) {
                        JsonObject image = new JsonObject();
                        image.addProperty("uid", uid);
                        image.addProperty("image_available", uid % 2 == 1);
                        if (uid % 2 == 1)
                            image.addProperty("image_url", "http://127.0.0.1:9/isolated-face/" + uid);
                        images.add(image);
                    }
                    data.add("items", images);
                    break;
                case "forgetByUid":
                    samples.remove(params.get("uid").getAsLong());
                    if (disconnectAfterWrite(socket, command)) return;
                    break;
                case "forget":
                    long personId = params.get("person_id").getAsLong();
                    samples.entrySet().removeIf(entry -> entry.getValue() == personId);
                    if (disconnectAfterWrite(socket, command)) return;
                    break;
                default:
                    throw new IllegalArgumentException("协议桩收到意外命令：" + command);
            }
            reply(socket, id, data);
        } catch (RuntimeException error) {
            failures.add(error);
            socket.close(1011, "隔离协议桩解析失败");
        }
    }

    @Override
    public void onMessage(WebSocket socket, ByteBuffer binary) {
        try {
            int length = binary.getInt();
            if (length < 1 || length > binary.remaining())
                throw new IllegalArgumentException("人脸二进制请求编号无效");
            byte[] requestId = new byte[length];
            binary.get(requestId);
            String id = new String(requestId, StandardCharsets.UTF_8);
            JsonObject request = pending.remove(id);
            if (request == null) throw new IllegalArgumentException("人脸图像缺少对应 JSON 请求");
            String command = request.get("cmd").getAsString();
            JsonObject params = request.getAsJsonObject("params");
            byte[] rgb = new byte[binary.remaining()];
            binary.get(rgb);
            frames.add(new Frame(command, params, rgb));
            JsonObject data = new JsonObject();
            switch (command) {
                case "detectFace":
                    JsonArray faces = new JsonArray();
                    for (int i = 0; i < faceCount; i++) {
                        JsonObject face = new JsonObject();
                        face.addProperty("x", 0.1);
                        face.addProperty("y", 0.2);
                        face.addProperty("w", 0.5);
                        face.addProperty("h", 0.6);
                        face.addProperty("score", 0.98);
                        faces.add(face);
                    }
                    data.add("faces", faces);
                    Runnable beforeReply = beforeNextDetectReply;
                    beforeNextDetectReply = null;
                    if (beforeReply != null) beforeReply.run();
                    break;
                case "register":
                    long uid = nextUid.incrementAndGet();
                    samples.put(uid, params.get("person_id").getAsLong());
                    data.addProperty("uid", uid);
                    Runnable beforeRegisterReply = beforeNextRegisterReply;
                    beforeNextRegisterReply = null;
                    if (beforeRegisterReply != null) beforeRegisterReply.run();
                    if (disconnectAfterWrite(socket, command)) return;
                    break;
                case "identify":
                    data.addProperty("person_id", identifyPersonId);
                    data.addProperty("similarity", 0.93);
                    data.addProperty("matched", matched);
                    Runnable beforeIdentity = beforeIdentifyReply;
                    if (beforeIdentity != null) beforeIdentity.run();
                    break;
                default:
                    throw new IllegalArgumentException("协议桩收到意外图像命令：" + command);
            }
            reply(socket, id, data);
        } catch (RuntimeException error) {
            failures.add(error);
            socket.close(1011, "隔离协议桩解析失败");
        }
    }

    private boolean disconnectAfterWrite(WebSocket socket, String command) {
        if (!command.equals(disconnectNextWrite)) return false;
        disconnectNextWrite = null;
        // 模拟服务端已经落库、但客户端没有收到回执；调用方只能查询核对。
        socket.close(1011, "隔离测试：写入已执行，回执中断");
        return true;
    }

    private static void reply(WebSocket socket, String id, JsonObject data) {
        JsonObject result = new JsonObject();
        result.addProperty("requestId", id);
        result.addProperty("code", 0);
        result.addProperty("message", "");
        result.add("data", data);
        socket.send(result.toString());
    }

    @Override
    public void close() throws Exception {
        stop(1000);
    }

    static final class Frame {
        final String command;
        final JsonObject params;
        final byte[] rgb;

        Frame(String command, JsonObject params, byte[] rgb) {
            this.command = command;
            this.params = params.deepCopy();
            this.rgb = Arrays.copyOf(rgb, rgb.length);
        }
    }
}
