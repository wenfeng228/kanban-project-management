package com.kanban.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BoardRepository extends JpaRepository<BoardEntity, Long> {
    Optional<BoardEntity> findByProject_Id(Long projectId);
    Optional<BoardEntity> findByIdAndProject_Owner_Id(Long id, Long ownerId);
    Optional<BoardEntity> findByProject_IdAndProject_Owner_Id(Long projectId, Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select board from BoardEntity board where board.id = :id")
    Optional<BoardEntity> lockById(@Param("id") Long id);
}
