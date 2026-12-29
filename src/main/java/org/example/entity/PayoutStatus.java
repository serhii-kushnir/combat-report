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
    private LocalDateTime updatedAt;
}
