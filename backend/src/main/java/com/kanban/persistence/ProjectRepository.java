package com.kanban.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectRepository extends JpaRepository<ProjectEntity, Long> {
    List<ProjectEntity> findByOwner_IdOrderByCreatedAtAscIdAsc(Long ownerId);
    Optional<ProjectEntity> findByIdAndOwner_Id(Long id, Long ownerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "delete from projects where id = :id and owner_id = :ownerId", nativeQuery = true)
    int deleteOwnedById(@Param("id") Long id, @Param("ownerId") Long ownerId);
}
