ALTER TABLE board_lists
    ADD COLUMN wip_limit INT NULL,
    ADD CONSTRAINT ck_board_lists_wip CHECK (wip_limit BETWEEN 1 AND 9999);

-- The entry time of an existing card cannot be inferred from its last edit.
ALTER TABLE cards ADD COLUMN entered_at DATETIME(6) NULL;
