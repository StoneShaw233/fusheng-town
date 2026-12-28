package town.fusheng;

import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.io.*;
import org.jline.terminal.TerminalBuilder;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Map;

@SpringBootApplication
public class Town implements ApplicationRunner {
    public static void main(String[] args) {
        var app = new SpringApplication(Town.class);
        app.setBannerMode(Banner.Mode.OFF);
        app.setLogStartupInfo(false);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (var ignored = app.run(args)) {
            // Close the context when the console exits.
        }
    }

    @Override public void run(ApplicationArguments args) throws Exception {
        var env = System.getenv();
        Path dir = Path.of(env.getOrDefault("TOWN_HOME", "saves")).toAbsolutePath();
        Files.createDirectories(dir);
        try (var channel = FileChannel.open(dir.resolve("game.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.tryLock()) {
            if (lock == null) throw new IOException("已有文字世界在运行，请先关闭它。");
            var file = dir.resolve("world.json");
            var store = new Store(file);
            World w;
            if (args.containsOption("new")) {
                if (Files.exists(file)) Files.copy(file, dir.resolve("backup-" + System.currentTimeMillis() + ".json"));
                w = World.start(Long.parseLong(env.getOrDefault("TOWN_SEED", "42")));
            } else w = store.read();
            var cloud = provider(args, dir, env);
            var engine = new WorldEngine(w, cloud, Integer.parseInt(env.getOrDefault("AI_MAX_CALLS_PER_GAME_DAY", "10")));
            store.save(w);
            System.out.println("存档 " + file);
            System.out.println(cloud == null ? "演练模式 · 规则驱动，不联网" : "云端模式 · 居民将通过 DeepSeek 作出选择");
            boolean realTime = !args.containsOption("turn-based");
            try (var tty = realTime && System.console() != null && !"dumb".equals(System.getenv("TERM"))
                    ? TerminalBuilder.builder().system(true).encoding(StandardCharsets.UTF_8).build() : null) {
                new Console(new InputStreamReader(System.in, StandardCharsets.UTF_8),
                        new OutputStreamWriter(System.out, StandardCharsets.UTF_8), store, engine,
                        realTime ? new GameClock(System::nanoTime) : null, tty).run();
            }
        }
    }

    private static DecisionPort provider(ApplicationArguments args, Path dir, Map<String,String> env) {
        if (!args.containsOption("online")) return null;
        if (!"deepseek".equals(env.get("AI_PROVIDER")) || env.getOrDefault("DEEPSEEK_API_KEY", "").isBlank()) {
            System.out.println("缺少 AI_PROVIDER=deepseek 或 DEEPSEEK_API_KEY，改用演练模式。");
            return null;
        }
        return new DeepSeek(dir, env, URI.create("https://api.deepseek.com/chat/completions"));
    }
}
