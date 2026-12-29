package org.example.repository;

import org.example.entity.PayoutStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PayoutStatusRepository extends JpaRepository<PayoutStatus, Long> {}
