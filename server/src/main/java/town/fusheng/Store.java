package town.fusheng;

import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.*;

final class Store {
    static final JsonMapper JSON = JsonMapper.builder().build();
    private final Path file;

    Store(Path file) { this.file = file; }

    World read() throws IOException {
        if (Files.notExists(file)) return World.start(42);
        var w = JSON.readValue(Files.readAllBytes(file), World.class);
        if (w == null || w.format != 1 || w.day < 1 || w.day > 30 || w.phase < 0 || w.phase > 2 ||
                w.people.size() != Resident.values().length || w.cashFen < 0) {
            throw new IOException("无法识别存档，已保留原文件 " + file);
        }
        return w;
    }

    void save(World w) throws IOException { write(file, w); }

    static void write(Path file, Object data) throws IOException {
        Path tmp = Files.createTempFile(file.toAbsolutePath().getParent(), ".saving-", ".tmp");
        try {
            Files.write(tmp, JSON.writeValueAsBytes(data));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
