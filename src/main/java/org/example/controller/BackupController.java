package org.example.controller;

import org.example.config.DatabaseBackup;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/backup")
public class BackupController {

    private final DatabaseBackup backup;
    private final List<String> admins;

    public BackupController(DatabaseBackup backup, @Value("${backup.admins:admin_skopa}") List<String> admins) {
        this.backup = backup;
        this.admins = admins;
    }

    // сторінка доступна лише адміністраторам
    private void check(Principal principal) {
        if (principal == null || !admins.contains(principal.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @GetMapping
    public String page(Principal principal) {
        check(principal);
        return "backup";
    }

    @GetMapping("/api")
    @ResponseBody
    public Map<String, Object> state(Principal principal) throws IOException {
        check(principal);
        return Map.of("settings", backup.settings(), "copies", backup.copies());
    }

    @PutMapping("/api")
    @ResponseBody
    public ResponseEntity<String> save(@RequestBody DatabaseBackup.Settings settings, Principal principal) {
        check(principal);
        try {
            backup.save(settings);
            return ResponseEntity.ok("Налаштування збережено");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Не збережено: " + e.getMessage());
        }
    }

    @PutMapping("/api/note")
    @ResponseBody
    public ResponseEntity<String> note(@RequestParam String name, @RequestParam(defaultValue = "") String note,
                                       Principal principal) throws IOException {
        check(principal);
        backup.setNote(name, note);
        return ResponseEntity.ok("Примітку збережено");
    }

    @PostMapping("/api/restore")
    @ResponseBody
    public ResponseEntity<String> restore(@RequestParam String name, Principal principal) {
        check(principal);
        try {
            backup.prepareRestore(name);
            return ResponseEntity.ok("Відновлення з " + name + " підготовлено. Перезапустіть застосунок, щоб воно відбулося.");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Помилка: " + e.getMessage());
        }
    }

    @PostMapping("/api")
    @ResponseBody
    public ResponseEntity<String> create(@RequestParam(defaultValue = "") String note, Principal principal) {
        check(principal);
        try {
            String name = backup.createNow();
            backup.setNote(name, note);
            return ResponseEntity.ok("Створено копію " + name);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("Помилка: " + e.getMessage());
        }
    }
}
