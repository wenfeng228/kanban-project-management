package com.kanban.persistence;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BoardListRepository extends JpaRepository<BoardListEntity, Long> {
    List<BoardListEntity> findByBoard_IdOrderByPositionAscIdAsc(Long boardId);
    Optional<BoardListEntity> findByIdAndBoard_Project_Owner_Id(Long id, Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select boardList from BoardListEntity boardList where boardList.id = :id")
    Optional<BoardListEntity> lockById(@Param("id") Long id);
}
