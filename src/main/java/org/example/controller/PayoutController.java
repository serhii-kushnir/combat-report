package org.example.controller;

import org.example.entity.FlightRecord;
import org.example.entity.PayoutStatus;
import org.example.repository.FlightRecordRepository;
import org.example.repository.PayoutStatusRepository;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/payments")
public class PayoutController {

    public record Row(Long id, Integer number, LocalDate date, String crew, String target,
                      String personnel, boolean paidMain, boolean paidGroup, String updatedBy,
                      FlightRecord record, PayoutStatus status) {}

    public record Paid(boolean paidMain, boolean paidGroup) {}

    public record ExportSheet(String name, List<List<String>> rows, List<String> colors,
                              List<List<Integer>> merges) {}

    // чинні ставки; для вже виплачених записів діє збережена сума
    private static final int MAIN_AMOUNT = 36540;
    private static final int GROUP_AMOUNT = 3000;

    private final FlightRecordRepository flights;
    private final PayoutStatusRepository statuses;

    public PayoutController(FlightRecordRepository flights, PayoutStatusRepository statuses) {
        this.flights = flights;
        this.statuses = statuses;
    }

    @GetMapping
    public String page() {
        return "payments";
    }

    @GetMapping("/api")
    @ResponseBody
    public List<Row> list() {
        Map<Long, PayoutStatus> paid = statuses.findAll().stream()
                .collect(Collectors.toMap(PayoutStatus::getFlightRecordId, Function.identity()));
        return flights.findAll().stream()
                .filter(PayoutController::isDestroyed)
                .sorted(Comparator.comparing(FlightRecord::getFlightDate,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(r -> {
                    PayoutStatus s = paid.getOrDefault(r.getId(), new PayoutStatus());
                    return new Row(r.getId(), r.getRecordNumber(), r.getFlightDate(), r.getCrew(),
                            r.getTarget(), r.getCrewPersonnel(), s.isPaidMain(), s.isPaidGroup(), s.getUpdatedBy(), r, s);
                })
                .toList();
    }

    @PutMapping("/api/{id}")
    @ResponseBody
    public ResponseEntity<Void> save(@PathVariable Long id, @RequestBody Paid paid, Principal principal) {
        if (!flights.existsById(id)) return ResponseEntity.notFound().build();
        PayoutStatus s = statuses.findById(id).orElseGet(PayoutStatus::new);
        s.setFlightRecordId(id);
        String user = principal != null ? principal.getName() : null;
        LocalDateTime now = LocalDateTime.now();
        if (paid.paidMain() != s.isPaidMain()) {
            s.setMainAmount(paid.paidMain() ? MAIN_AMOUNT : null);
            s.setMainAt(paid.paidMain() ? now : null);
            s.setMainBy(paid.paidMain() ? user : null);
        }
        if (paid.paidGroup() != s.isPaidGroup()) {
            s.setGroupAmount(paid.paidGroup() ? GROUP_AMOUNT : null);
            s.setGroupAt(paid.paidGroup() ? now : null);
            s.setGroupBy(paid.paidGroup() ? user : null);
        }
        s.setPaidMain(paid.paidMain());
        s.setPaidGroup(paid.paidGroup());
        s.setUpdatedBy(principal != null ? principal.getName() : null);
        s.setUpdatedAt(LocalDateTime.now());
        statuses.save(s);
        return ResponseEntity.ok().build();
    }

    /** Формує xlsx з таблиць, які зараз показані на сторінці. */
    @PostMapping("/api/export")
    @ResponseBody
    public ResponseEntity<byte[]> export(@RequestBody List<ExportSheet> sheets) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Font bold = wb.createFont();
            bold.setBold(true);
            CellStyle header = border(wb);
            header.setFont(bold);
            header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setWrapText(true);
            CellStyle text = border(wb);
            text.setWrapText(true);
            CellStyle money = border(wb);
            money.setDataFormat(wb.createDataFormat().getFormat("#,##0 \"₴\""));

            // Кольори рядків: зелений - виплачено все, жовтий - частково
            CellStyle green = border(wb);
            green.cloneStyleFrom(text);
            green.setFillForegroundColor(IndexedColors.LIGHT_GREEN.getIndex());
            green.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            CellStyle yellow = border(wb);
            yellow.cloneStyleFrom(text);
            yellow.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
            yellow.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            for (ExportSheet data : sheets) {
                Sheet sheet = wb.createSheet(data.name());
                for (int i = 0; i < data.rows().size(); i++) {
                    org.apache.poi.ss.usermodel.Row row = sheet.createRow(i);
                    List<String> values = data.rows().get(i);
                    for (int j = 0; j < values.size(); j++) {
                        Cell cell = row.createCell(j);
                        String value = values.get(j);
                        String color = data.colors() != null && i < data.colors().size() ? data.colors().get(i) : "";
                        cell.setCellStyle(i == 0 || "header".equals(color) ? header
                                : "paid".equals(color) ? green
                                  : "partial".equals(color) ? yellow : text);
                        if (i > 0 && value.endsWith("₴")) {
                            cell.setCellValue(Double.parseDouble(value.replaceAll("[^0-9]", "")));
                            cell.setCellStyle(money);
                        } else {
                            cell.setCellValue(value);
                        }
                    }
                }
                // Об'єднані комірки добової виплати: [рядок, колонка, кількість рядків]
                if (data.merges() != null) {
                    for (List<Integer> m : data.merges()) {
                        sheet.addMergedRegion(new org.apache.poi.ss.util.CellRangeAddress(
                                m.get(0), m.get(0) + m.get(2) - 1, m.get(1), m.get(1)));
                    }
                }
                if (!data.rows().isEmpty()) {
                    for (int j = 0; j < data.rows().get(0).size(); j++) sheet.setColumnWidth(j, 22 * 256);
                }
            }
            wb.write(out);
            return ResponseEntity.ok()
                    .header("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                    .header("Content-Disposition", "attachment; filename=payments.xlsx")
                    .body(out.toByteArray());
        }
    }

    private static CellStyle border(XSSFWorkbook wb) {
        CellStyle style = wb.createCellStyle();
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        style.setVerticalAlignment(VerticalAlignment.TOP);
        return style;
    }

    private static boolean isDestroyed(FlightRecord r) {
        return r.getEvent() != null && r.getEvent().trim().equalsIgnoreCase("Знищення цілі");
    }
}