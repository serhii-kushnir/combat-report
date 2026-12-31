package org.example;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CombatReportApplication {
    public static void main(String[] args) {
        org.example.config.DatabaseBackup.applyPendingRestore();
        SpringApplication.run(CombatReportApplication.class, args);
    }
}