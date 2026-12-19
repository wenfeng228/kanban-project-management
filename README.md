# Kanban Project Management

## Overview

A single-owner Kanban application for organizing projects, lists, and cards. The React frontend calls a Spring Boot API, and changes persist in MySQL across refreshes and service restarts.

## Tech Stack

- **Backend:** Java 21, Spring Boot 3.5, Spring Security, JWT, Spring Data JPA
- **Frontend:** React, TypeScript, Redux Toolkit, Bootstrap
- **Database:** MySQL, Hibernate, Flyway
- **Deployment:** Docker Compose, Nginx
- **Testing:** JUnit, Testcontainers, Vitest, Playwright

## Architecture

The React frontend calls the Spring Boot REST API through Nginx. Spring Security validates the owner's JWT; transactional services persist projects, lists, and cards in MySQL. Flyway applies the schema during backend startup.

## Key Features

- Secure owner authentication with JWT
- Project and Kanban board management
- List and card CRUD operations
- Card movement and ordering
- Transactional updates and concurrency control
- Persistent MySQL storage

## Source Map

- [REST endpoints](backend/src/main/java/com/kanban/api/) — request contracts and domain errors.
- [CardService](backend/src/main/java/com/kanban/domain/CardService.java) and [ListService](backend/src/main/java/com/kanban/domain/ListService.java) — transactional moves, ordered locks and revalidation.
- `backend/src/main/java/com/kanban/security/` — JWT authentication.
- `backend/src/main/resources/db/migration/` — Flyway schema.
- [React features](frontend/src/features/) and [Redux board state](frontend/src/state/boardSlice.ts) — controls, serialized writes and stale-response protection.

## Quick Start

Prerequisites: Docker Desktop with Compose, Python 3, and Make. From this repository's root:

```bash
make up
```

Open **http://127.0.0.1:3000**.

Use **First-time setup** to create the single owner account on a fresh database, then sign in. `make up` generates private, ignored credentials in `.local/demo.env` once. Keep that file with the persistent MySQL volume.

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

Card mutations lock the affected lists in ID order and recheck ownership after acquiring locks. A move updates both lists transactionally. Frontend writes are serialized per board; previous reads or errors cannot overwrite a newer view or session. The repository uses CI for backend verification and frontend type checking, unit tests, and builds.
