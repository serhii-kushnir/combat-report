package org.example.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Резервні копії бази H2: автоматичні за розкладом і вручну. */
@Configuration
@EnableScheduling
public class DatabaseBackup {

    /** days: дні тижня 1 (пн) - 7 (нд); keep: скільки автоматичних копій зберігати. */
    public record Settings(boolean auto, List<Integer> days, int hour, int keep, String folder) {}

    public record Copy(String name, long size, String note) {}

    private static final Logger log = LoggerFactory.getLogger(DatabaseBackup.class);
    private static final Path SETTINGS_FILE = Paths.get("./data/backup-settings.properties");

    private static final Path DATABASE = Paths.get("./data/combat-db.mv.db");
    private static final Path PENDING = Paths.get("./data/restore-pending.mv.db");

    // примітки зберігаються окремо від бази, тому відновлення їх не стирає
    private static final Path NOTES_FILE = Paths.get("./data/backup-notes.properties");

    private final JdbcTemplate jdbc;

    public DatabaseBackup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public synchronized Settings settings() throws IOException {
        Properties p = new Properties();
        if (Files.exists(SETTINGS_FILE)) {
            try (Reader in = Files.newBufferedReader(SETTINGS_FILE)) {
                p.load(in);
            }
        }
        List<Integer> days = Arrays.stream(p.getProperty("days", "1,2,3,4,5,6,7").split(","))
                .filter(d -> !d.isBlank()).map(Integer::parseInt).toList();
        return new Settings(Boolean.parseBoolean(p.getProperty("auto", "true")), days,
                Integer.parseInt(p.getProperty("hour", "0")), Integer.parseInt(p.getProperty("keep", "30")),
                p.getProperty("folder", "./backups"));
    }

    public synchronized void save(Settings s) throws IOException {
        if (s.folder() == null || s.folder().isBlank() || s.hour() < 0 || s.hour() > 23 || s.keep() < 1 || s.days() == null) {
            throw new IllegalArgumentException("Перевірте папку, годину (0-23) та кількість копій");
        }
        Files.createDirectories(Paths.get(s.folder()));
        Properties p = new Properties();
        p.setProperty("auto", String.valueOf(s.auto()));
        p.setProperty("days", String.join(",", s.days().stream().map(String::valueOf).toList()));
        p.setProperty("hour", String.valueOf(s.hour()));
        p.setProperty("keep", String.valueOf(s.keep()));
        p.setProperty("folder", s.folder().trim());
        Files.createDirectories(SETTINGS_FILE.getParent());
        try (Writer out = Files.newBufferedWriter(SETTINGS_FILE)) {
            p.store(out, null);
        }
    }

    public List<Copy> copies() throws IOException {
        Path folder = Paths.get(settings().folder());
        if (!Files.isDirectory(folder)) return List.of();
        Properties notes = notes();
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(f -> f.getFileName().toString().matches("db-.*\\.zip"))
                    .sorted(Comparator.reverseOrder())
                    .map(f -> new Copy(f.getFileName().toString(), f.toFile().length(), notes.getProperty(f.getFileName().toString(), "")))
                    .toList();
        }
    }

    private Properties notes() throws IOException {
        Properties p = new Properties();
        if (Files.exists(NOTES_FILE)) {
            try (Reader in = Files.newBufferedReader(NOTES_FILE)) {
                p.load(in);
            }
        }
        return p;
    }

    public synchronized void setNote(String name, String note) throws IOException {
        Properties p = notes();
        String text = note == null ? "" : note.trim();
        if (text.isEmpty()) p.remove(name);
        else p.setProperty(name, text.length() > 300 ? text.substring(0, 300) : text);
        Files.createDirectories(NOTES_FILE.getParent());
        try (Writer out = Files.newBufferedWriter(NOTES_FILE)) {
            p.store(out, null);
        }
    }

    public synchronized String createNow() throws IOException {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
        return create(Paths.get(settings().folder()), "db-" + stamp + ".zip");
    }

    /** Готує відновлення: саму базу буде замінено під час наступного запуску. */
    public synchronized void prepareRestore(String name) throws IOException {
        if (copies().stream().noneMatch(c -> c.name().equals(name))) {
            throw new IllegalArgumentException("Копію не знайдено");
        }
        Path source = Paths.get(settings().folder()).resolve(name);
        setNote(createNow(), "Перед відновленням з " + name); // копія поточного стану
        Path temp = PENDING.resolveSibling("restore-pending.tmp");
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(source))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.getName().endsWith("combat-db.mv.db")) {
                    Files.copy(zip, temp, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(temp, PENDING, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
            }
        }
        throw new IOException("В архіві немає файлу бази");
    }

    /** Викликається до запуску Spring, поки база ще не відкрита. */
    public static void applyPendingRestore() {
        if (!Files.exists(PENDING)) return;
        try {
            if (Files.exists(DATABASE)) {
                String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
                Files.move(DATABASE, DATABASE.resolveSibling("before-restore-" + stamp + ".mv.db"));
            }
            Files.move(PENDING, DATABASE);
            log.info("Базу відновлено з резервної копії");
        } catch (IOException e) {
            throw new UncheckedIOException("Не вдалося відновити базу з резервної копії", e);
        }
    }

    /** Перевірка розкладу: під час запуску і далі кожні 10 хвилин. */
    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 */10 * * * *")
    public synchronized void scheduled() {
        try {
            Settings s = settings();
            LocalDateTime now = LocalDateTime.now();
            if (!s.auto() || now.getHour() < s.hour() || !s.days().contains(now.getDayOfWeek().getValue())) return;
            Path folder = Paths.get(s.folder());
            String name = "db-" + LocalDate.now() + ".zip";
            if (Files.exists(folder.resolve(name))) return;
            create(folder, name);
            removeOld(folder, s.keep());
        } catch (Exception e) {
            log.error("Не вдалося створити резервну копію бази", e);
        }
    }

    private String create(Path folder, String name) throws IOException {
        Path absolute = folder.toAbsolutePath();
        Files.createDirectories(absolute);
        Path temp = absolute.resolve("unfinished.tmp");
        renameOldRestoreFiles();
        jdbc.execute("BACKUP TO '" + temp.toString().replace("'", "''") + "'");
        Files.move(temp, absolute.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        log.info("Резервну копію бази створено: {}", absolute.resolve(name));
        return name;
    }

    // H2 вважає всі файли "combat-db.*" частинами бази, і зайвий .mv.db ламає BACKUP (duplicate entry)
    private void renameOldRestoreFiles() throws IOException {
        Path data = DATABASE.getParent();
        if (!Files.isDirectory(data)) return;
        try (DirectoryStream<Path> old = Files.newDirectoryStream(data, "combat-db.before-restore-*.mv.db")) {
            for (Path file : old) {
                Files.move(file, data.resolve(file.getFileName().toString().substring("combat-db.".length())));
            }
        }
    }

    // видаляються лише старі автоматичні копії, ручні залишаються
    private void removeOld(Path folder, int keep) throws IOException {
        List<Path> auto;
        try (Stream<Path> files = Files.list(folder)) {
            auto = files.filter(f -> f.getFileName().toString().matches("db-\\d{4}-\\d{2}-\\d{2}\\.zip"))
                    .sorted().toList();
        }
        for (int i = 0; i < auto.size() - keep; i++) {
            Files.delete(auto.get(i));
        }
    }
}
