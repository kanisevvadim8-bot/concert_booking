#!/usr/bin/env bash
# Запуск сайта: ./run.sh   (нужны JDK 17+ и Maven; PostgreSQL уже должен работать)
set -e
export CONCERT_DB_USER="${CONCERT_DB_USER:-concert_app}"
if [ -z "$CONCERT_DB_PASSWORD" ]; then read -r -s -p "Пароль роли $CONCERT_DB_USER: " CONCERT_DB_PASSWORD; echo; export CONCERT_DB_PASSWORD; fi
mvn -q compile exec:java
