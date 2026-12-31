package org.example.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "payout_status")
@Data
public class PayoutStatus {
    @Id
    @Column(name = "flight_record_id")
    private Long flightRecordId;
    private boolean paidMain;
    private boolean paidGroup;
    private String updatedBy;
    // сума, дата та автор фіксуються в момент позначення виплати
    private Integer mainAmount;
    private LocalDateTime mainAt;
    private String mainBy;
    private Integer groupAmount;
    private LocalDateTime groupAt;
    private String groupBy;
    private LocalDateTime updatedAt;
}
