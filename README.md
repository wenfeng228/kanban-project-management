# Kanban

A personal project board for keeping work in progress under control. Set a limit on a list, see how long a card has waited and find it again by title, notes or #ID. Drag cards or use the move controls with a keyboard.

![Webhook delivery board with two of two slots taken in In Progress](docs/board.png)

## Quick Start

Prerequisites: Docker Desktop with Compose, Python 3, and Make. From this repository's root:

```bash
make up
```

Open **http://127.0.0.1:3000**.

Use **First-time setup** to create the single owner account on a fresh database, then sign in. `make up` generates private, ignored credentials in `.local/demo.env` once. Keep that file with the persistent MySQL volume.

## The last available slot

Set **In Progress → … → WIP limit** to two. Move one card in. Open another tab on the same board. Both tabs now show one free slot. Move a different card into that slot in each tab. Refresh after the second request. Only one move can commit. Neither card disappears.

| Operation | Contract |
| --- | --- |
| Set a limit | `PUT /api/lists/{id}/limit` with `{"limit":2}`. Range 1–9,999. Lowering it below current occupancy returns HTTP 409. |
| Remove a limit | `DELETE /api/lists/{id}/limit`. Existing cards stay in place. |
| Create or move into a full list | HTTP 409, `WIP_LIMIT`. The transaction leaves the source and destination intact. |
| Reorder a full list | Allowed. Only creation and a move across lists set `enteredAt`. Older cards without a recorded entry time show no age. |

The [limit setter](backend/src/main/java/com/kanban/domain/ListService.java), [create and move paths](backend/src/main/java/com/kanban/domain/CardService.java) lock the same parent row before checking occupancy at READ COMMITTED. Counting first would let both transactions act on the same free slot. Filters change visibility only. Hidden cards still count and positions always refer to the full list.

## Reading a board

```mermaid
flowchart TD
    U[React / Redux] -->|Bearer token| N[Nginx]
    N -->|/api| S[Spring Security]
    S --> A[REST controllers]
    A --> R[ProjectService]
    A --> W[CardService / ListService]
    R -->|Owner lookup and fetch join| D[(MySQL)]
    W -->|Row locks and ordered writes| D
```

The [read path](backend/src/main/java/com/kanban/domain/ProjectService.java) resolves the board by project and owner. One [left fetch join](backend/src/main/java/com/kanban/persistence/BoardListRepository.java) then loads all lists with their cards, keeping empty lists. Both levels sort by position and break ties by ID. Appending uses a count under the parent lock. Moving returns snapshots from the collections already in memory.

| Lists | Cards | Before | Current |
| ---: | ---: | ---: | ---: |
| 3 | 2 | 7 | 2 |
| 23 | 22 | 27 | 2 |

Prepared statements inside `getBoard`, measured on MySQL 8.4 with Hibernate statistics. The [test](backend/src/test/java/com/kanban/persistence/TransactionConcurrencyIT.java) reads both sizes in separate transactions and asserts a constant budget of at most two. Authentication, HTTP and rendering are outside the measurement. Rows transferred and browser work still grow with the board.

## Moving a card

```mermaid
sequenceDiagram
    participant UI as Board
    participant API as CardService
    participant DB as InnoDB
    UI->>API: Move card from B to A, final index 0
    API->>DB: Check owner and board
    API->>DB: Lock min(A,B) then max(A,B)
    API->>DB: Clear entity cache and re-read membership
    alt Source changed
        API-->>UI: Conflict, no partial move
    else Different list at capacity
        API-->>UI: 409 WIP_LIMIT
    else Space available or reorder
        API->>DB: Reindex affected lists and commit
        API-->>UI: Updated lists
        UI->>API: GET current board
    end
```

- [Card moves](backend/src/main/java/com/kanban/domain/CardService.java) use the same lock order in both directions. The target index refers to the list **after** removal. Dense positions simplify reads but can require rewriting a long suffix.
- [List changes](backend/src/main/java/com/kanban/persistence/BoardListEntity.java) update only dirty columns. Otherwise an older rename can inadvertently restore an obsolete position after a concurrent reorder.
- [Client recovery](frontend/src/test/board.test.tsx) keeps an unconfirmed draft when the write response is lost. A confirmed write followed by a failed GET clears the draft. Both outcomes stop queued writes and require a successful refresh. Check the committed state before resubmitting. There is no server-side deduplication of new POST requests. The [browser test](tests/e2e.spec.ts) lets the server commit the card and drops its 201 response.
- [Concurrency tests](backend/src/test/java/com/kanban/persistence/TransactionConcurrencyIT.java) exercise the last-slot race, reordering at capacity, opposing moves, rollback, deletion, and a rename from a stale snapshot. Run `mvn -Dit.test=TransactionConcurrencyIT verify` inside `backend` with Java 21 and Docker.

## Stop

```bash
make down
```

The MySQL volume persists across restarts.

## Testing

**Backend**

```bash
cd backend
mvn clean verify
```

**Frontend**

```bash
cd frontend
npm ci
npm run typecheck
npm run test -- --run
npm run build
```

**End-to-End**

[Playwright](tests/e2e.spec.ts) covers owner setup, login, CRUD, moving cards, mobile overflow and refresh. [Deployment verification](tests/deployment.sh) checks account privileges, network isolation and restart durability on a disposable Compose stack. CI runs both.

## Scope

This is a single-owner, local-first application. It is not a multi-tenant SaaS service. First-time setup is only allowed once per database. The password is at least eight characters and at most 72 UTF-8 bytes (BCrypt's limit). Public deployment would require TLS, authentication abuse controls, and an explicit secure provisioning procedure.
