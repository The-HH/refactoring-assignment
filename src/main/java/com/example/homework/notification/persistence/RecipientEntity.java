package com.example.homework.notification.persistence;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.Locale;

@Entity
@Table(name = "recipient")
@Getter(AccessLevel.PACKAGE)
@Accessors(fluent = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecipientEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(columnDefinition = "text", nullable = false, updatable = false, unique = true)
    private String target;

    private boolean blocked;

    RecipientEntity(String target) {
        this.target = target;
    }

    static String lockKey(String target) {
        return target.toLowerCase(Locale.ROOT);
    }
}
