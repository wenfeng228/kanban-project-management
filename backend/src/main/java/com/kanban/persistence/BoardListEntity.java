package com.kanban.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;

@Entity
// A rename and a reorder can commit independently without writing each other's columns.
@DynamicUpdate
@Table(name = "board_lists")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BoardListEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "board_id", nullable = false)
    private BoardEntity board;

    @Setter
    @Column(nullable = false, length = 120)
    private String name;

    @Setter
    @Column(nullable = false)
    private int position;

    @Setter
    @Column(name = "wip_limit")
    private Integer wipLimit;

    @OneToMany(mappedBy = "boardList")
    @OrderBy("position ASC, id ASC")
    private List<CardEntity> cards = new ArrayList<>();

    public BoardListEntity(BoardEntity board, String name, int position) {
        this.board = board;
        this.name = name;
        this.position = position;
    }
}
