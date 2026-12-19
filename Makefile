.PHONY: up down

PROJECT := kanban-demo
ENV_FILE := .local/demo.env
COMPOSE = docker compose --project-name $(PROJECT) --env-file $(ENV_FILE)

up:
	python3 scripts/local_config.py
	set -a; . $(ENV_FILE); set +a; KANBAN_PREFLIGHT_USE_ENV=1 bash tests/deployment.sh preflight
	$(COMPOSE) up -d --build --wait
	@echo "Open http://127.0.0.1:3000"

down:
	@if test -f $(ENV_FILE); then $(COMPOSE) down; else echo "No local demo configuration; nothing to stop"; fi
