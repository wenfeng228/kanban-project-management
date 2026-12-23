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

    int countByBoard_Id(Long boardId);

    @Query("""
            select lane from BoardListEntity lane
            left join fetch lane.cards
            where lane.board.id = :boardId
            order by lane.position, lane.id
            """)
    List<BoardListEntity> findWithCards(@Param("boardId") Long boardId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select boardList from BoardListEntity boardList where boardList.id = :id")
    Optional<BoardListEntity> lockById(@Param("id") Long id);
}
