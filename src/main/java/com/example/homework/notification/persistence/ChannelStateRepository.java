package com.example.homework.notification.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface ChannelStateRepository extends JpaRepository<ChannelStateEntity, String> {
    @Modifying
    @Query(value = "insert into channel_state(channel) values (?1) on conflict (channel) do nothing", nativeQuery = true)
    void ensureExists(String channel);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    ChannelStateEntity findByChannel(String channel);
}
