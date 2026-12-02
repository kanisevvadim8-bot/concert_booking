@echo off
chcp 65001 >nul
rem Запуск сайта: run.cmd   (нужны JDK 17+ и Maven; PostgreSQL уже должен работать)
if "%CONCERT_DB_USER%"=="" set CONCERT_DB_USER=concert_app
if "%CONCERT_DB_PASSWORD%"=="" set /p CONCERT_DB_PASSWORD=Пароль роли %CONCERT_DB_USER%: 
mvn -q compile exec:java
