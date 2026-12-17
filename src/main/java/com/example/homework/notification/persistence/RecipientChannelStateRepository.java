package com.example.homework.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

interface RecipientChannelStateRepository extends JpaRepository<RecipientChannelStateEntity, Long> {
    Optional<RecipientChannelStateEntity> findByRecipientAndChannel(RecipientEntity recipient, String channel);
}
