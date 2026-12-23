package com.kanban.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CardRepository extends JpaRepository<CardEntity, Long> {
    int countByBoardList_Id(Long listId);
    List<CardEntity> findByBoardList_IdOrderByPositionAscIdAsc(Long listId);
    Optional<CardEntity> findByIdAndBoardList_Board_Project_Owner_Id(Long id, Long ownerId);
}
