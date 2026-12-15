package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Discord Rich Presence без сторонних библиотек: общаемся с запущенным Discord через его локальный канал
 * (Windows — \\.\pipe\discord-ipc-N, Linux/macOS — сокет discord-ipc-N).
 * Название («Играет в ...») и картинка берутся из приложения на discord.com/developers — его ID пишется в
 * config (discord_app_id), картинка загружается туда же в Rich Presence → Art Assets с ключом «logo».
 */
public final class DiscordRpc {
    private static final long START = System.currentTimeMillis() / 1000;
    private static volatile boolean threadStarted;
    private static Pipe pipe;
    private static String lastJson = "";
    private static boolean wasEnabled;

    private DiscordRpc() {}

    /** Запуск фонового потока (один раз при старте игры). */
    public static void start() {
        if (threadStarted) return;
        if (System.getProperty("chestbot.launcherRpc") != null) return; // статус ставит лаунчер
        threadStarted = true;
        Thread t = new Thread(DiscordRpc::loop, "ChestBot-DiscordRPC");
        t.setDaemon(true);
        t.start();
    }

    private static void loop() {
        while (true) {
            try {
                boolean on = ChestBotConfig.discordRpc && !ChestBotConfig.discordAppId.isBlank();
                if (on) {
                    if (pipe == null) connect();
                    if (pipe != null) {
                        String json = activityJson();
                        if (!json.equals(lastJson)) { send(json); lastJson = json; }
                    }
                    wasEnabled = true;
                } else if (wasEnabled) {
                    if (pipe != null) send("null"); // убрать статус
                    close();
                    wasEnabled = false;
                }
            } catch (Exception e) {
                close(); // Discord закрыт или перезапущен — попробуем позже
            }
            try { Thread.sleep(5000); } catch (InterruptedException ignored) { return; }
        }
    }

    // ---------- что показываем ----------

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(' ');
            else b.append(c);
        }
        return b.toString();
    }

    private static String fill(String s) {
        MinecraftClient mc = MinecraftClient.getInstance();
        String server = "в меню";
        if (mc.world != null) {
            ServerInfo si = mc.getCurrentServerEntry();
            server = si != null ? si.address : "одиночная игра";
        }
        String nick = mc.getSession() != null ? mc.getSession().getUsername() : "";
        return s.replace("{server}", server).replace("{nick}", nick).replace("{version}", ChestBotConfig.rpcVersion);
    }

    private static String button(String label, String url) {
        if (label.isBlank() || !(url.startsWith("https://") || url.startsWith("http://"))) return null;
        return "{\"label\":\"" + esc(label.length() > 31 ? label.substring(0, 31) : label) + "\",\"url\":\"" + esc(url) + "\"}";
    }

    private static String activityJson() {
        StringBuilder a = new StringBuilder("{");
        String details = fill(ChestBotConfig.rpcDetails);
        String state = fill(ChestBotConfig.rpcShowServer ? "Сервер: {server}" : ChestBotConfig.rpcState);
        if (!details.isBlank()) a.append("\"details\":\"").append(esc(details)).append("\",");
        if (!state.isBlank()) a.append("\"state\":\"").append(esc(state)).append("\",");
        a.append("\"timestamps\":{\"start\":").append(START).append("},");
        a.append("\"assets\":{\"large_image\":\"").append(esc(ChestBotConfig.rpcImage))
                .append("\",\"large_text\":\"").append(esc(ChestBotConfig.rpcName)).append(' ').append(esc(ChestBotConfig.rpcVersion)).append("\"}");
        String b1 = button(ChestBotConfig.rpcButton1, ChestBotConfig.rpcButton1Url);
        String b2 = button(ChestBotConfig.rpcButton2, ChestBotConfig.rpcButton2Url);
        if (b1 != null || b2 != null) {
            a.append(",\"buttons\":[");
            if (b1 != null) a.append(b1);
            if (b1 != null && b2 != null) a.append(',');
            if (b2 != null) a.append(b2);
            a.append(']');
        }
        return a.append('}').toString();
    }

    // ---------- протокол ----------

    private static void connect() throws IOException {
        for (int i = 0; i < 10; i++) {
            Pipe p = Pipe.open(i);
            if (p == null) continue;
            pipe = p;
            try {
                write(0, "{\"v\":1,\"client_id\":\"" + esc(ChestBotConfig.discordAppId.trim()) + "\"}");
                read(); // READY
                lastJson = "";
                return;
            } catch (IOException e) {
                close();
            }
        }
    }

    private static void send(String activity) throws IOException {
        long pid = ProcessHandle.current().pid();
        write(1, "{\"cmd\":\"SET_ACTIVITY\",\"args\":{\"pid\":" + pid + ",\"activity\":" + activity + "},\"nonce\":\""
                + UUID.randomUUID() + "\"}");
        read();
    }

    private static void write(int op, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buf = ByteBuffer.allocate(8 + body.length).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(op).putInt(body.length).put(body);
        pipe.write(buf.array());
    }

    private static String read() throws IOException {
        byte[] head = pipe.read(8);
        ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        h.getInt();
        int len = h.getInt();
        if (len < 0 || len > 1 << 20) throw new IOException("bad frame");
        return new String(pipe.read(len), StandardCharsets.UTF_8);
    }

    private static void close() {
        if (pipe != null) try { pipe.close(); } catch (Exception ignored) { }
        pipe = null;
        lastJson = "";
    }

    /** Канал до Discord: Windows — именованный канал, остальные ОС — unix-сокет. */
    private interface Pipe extends Closeable {
        void write(byte[] b) throws IOException;
        byte[] read(int n) throws IOException;

        static Pipe open(int i) {
            String os = System.getProperty("os.name", "").toLowerCase();
            try {
                if (os.contains("win")) {
                    RandomAccessFile f = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + i, "rw");
                    return new Pipe() {
                        public void write(byte[] b) throws IOException { f.write(b); }
                        public byte[] read(int n) throws IOException { byte[] b = new byte[n]; f.readFully(b); return b; }
                        public void close() throws IOException { f.close(); }
                    };
                }
                String[] dirs = {System.getenv("XDG_RUNTIME_DIR"), System.getenv("TMPDIR"), System.getenv("TMP"), "/tmp"};
                for (String d : dirs) {
                    if (d == null) continue;
                    for (String sub : new String[]{"", "app/com.discordapp.Discord/", "snap.discord/"}) {
                        File sock = new File(d, sub + "discord-ipc-" + i);
                        if (!sock.exists()) continue;
                        SocketChannel ch = SocketChannel.open(StandardProtocolFamily.UNIX);
                        ch.connect(UnixDomainSocketAddress.of(sock.toPath()));
                        return new Pipe() {
                            public void write(byte[] b) throws IOException {
                                ByteBuffer bb = ByteBuffer.wrap(b);
                                while (bb.hasRemaining()) ch.write(bb);
                            }
                            public byte[] read(int n) throws IOException {
                                ByteBuffer bb = ByteBuffer.allocate(n);
                                while (bb.hasRemaining()) if (ch.read(bb) < 0) throw new IOException("closed");
                                return bb.array();
                            }
                            public void close() throws IOException { ch.close(); }
                        };
                    }
                }
            } catch (Exception ignored) { }
            return null;
        }
    }
}
