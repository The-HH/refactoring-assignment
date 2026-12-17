package com.example.homework.notification.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface RecipientRepository extends JpaRepository<RecipientEntity, Long> {
    @Modifying
    @Query(value = "insert into recipient(target) values (?1) on conflict (target) do nothing", nativeQuery = true)
    void ensureExists(String target);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    RecipientEntity findByTarget(String target);
}
