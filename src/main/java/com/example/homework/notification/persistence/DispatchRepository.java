package com.example.homework.notification.persistence;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

interface DispatchRepository extends JpaRepository<DispatchEntity, Long> {
    @Override
    @EntityGraph(attributePaths = "recipient")
    Optional<DispatchEntity> findById(Long id);

    @EntityGraph(attributePaths = "recipient")
    List<DispatchEntity> findByOrderByIdDesc(Limit limit);

    @EntityGraph(attributePaths = "recipient")
    List<DispatchEntity> findByIdLessThanOrderByIdDesc(Long beforeId, Limit limit);
}
