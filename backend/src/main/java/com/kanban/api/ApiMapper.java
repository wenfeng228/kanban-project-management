package com.kanban.api;

import com.kanban.domain.ProjectService;
import com.kanban.persistence.UserEntity;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface ApiMapper {
    ApiDtos.Owner toOwner(UserEntity source);
    ApiDtos.Project toProject(ProjectService.ProjectView source);
    ApiDtos.Card toCard(ProjectService.CardView source);
    ApiDtos.BoardList toBoardList(ProjectService.ListView source);
    ApiDtos.Board toBoard(ProjectService.BoardView source);
    ApiDtos.MoveResult toMoveResult(ProjectService.MoveView source);
}
