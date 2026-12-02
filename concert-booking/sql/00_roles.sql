-- Роли для работы приложения. Выполнять под суперпользователем (postgres) ДО восстановления дампа:
-- дамп содержит GRANT на role_viewer / role_manager / role_admin, а сами роли в нём не хранятся.
-- Скрипт можно запускать повторно.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'role_viewer')  THEN CREATE ROLE role_viewer  NOLOGIN; END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'role_manager') THEN CREATE ROLE role_manager NOLOGIN; END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'role_admin')   THEN CREATE ROLE role_admin   NOLOGIN; END IF;
END $$;

-- role_manager только изменяет данные (INSERT/UPDATE), читать таблицы он может как участник role_viewer
GRANT role_viewer  TO role_manager;
GRANT role_manager TO role_admin;

-- Учётная запись приложения: права role_manager (чтение + бронирование, оплата, отмена; удалять данные нельзя)
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'concert_app') THEN
        CREATE ROLE concert_app LOGIN PASSWORD 'ЗАМЕНИТЕ_ПАРОЛЬ' IN ROLE role_manager;
    END IF;
END $$;
-- Задайте свой пароль (и используйте его в переменной CONCERT_DB_PASSWORD):
-- ALTER ROLE concert_app PASSWORD 'ваш_пароль';
