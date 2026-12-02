-- Безопасность: проверки прав. Блоки 1–3 выполнять под postgres, блок 4 — под concert_app (отдельное подключение).

-- 1. Кто может входить и какие у ролей атрибуты
SELECT rolname, rolcanlogin, rolsuper, rolcreatedb, rolcreaterole FROM pg_roles
 WHERE rolname IN ('role_viewer','role_manager','role_admin','concert_app','postgres') ORDER BY rolname;

-- 2. Членство в ролях
SELECT r.rolname AS member, g.rolname AS member_of
  FROM pg_auth_members m JOIN pg_roles r ON r.oid = m.member JOIN pg_roles g ON g.oid = m.roleid
 WHERE r.rolname IN ('role_manager','role_admin','concert_app') ORDER BY 1, 2;

-- 3. Права на таблицы (принцип наименьших привилегий)
SELECT grantee, table_name, string_agg(privilege_type, ', ' ORDER BY privilege_type) AS privileges
  FROM information_schema.role_table_grants
 WHERE table_schema = 'public' AND grantee IN ('role_viewer','role_manager','role_admin')
 GROUP BY grantee, table_name ORDER BY table_name, grantee;
SHOW password_encryption;   -- ожидается scram-sha-256

-- 4. Под concert_app (psql -U concert_app -d concert_booking): каждая команда ниже должна дать permission denied (42501)
-- DELETE FROM client WHERE id_client = 3;
-- INSERT INTO artist (id_artist, name, genre) VALUES (99, 'X', 'Y');
-- UPDATE concert SET concert_date = now() WHERE id_concert = 1;
-- DROP TABLE ticket;
-- а эти должны проходить: SELECT * FROM concert;  CALL book_ticket(3, 2, 3, 1, 1);  (затем ROLLBACK, если в транзакции)

-- 5. Необязательно: блокировка пользователя после 3 неудачных входов за 10 минут (check_and_block + триггер).
-- Выполнять под postgres на тестовой роли, не на рабочих учётных записях:
-- CREATE ROLE test_block_user LOGIN PASSWORD 'x';
-- INSERT INTO login_attempts (username, success) VALUES ('test_block_user', false), ('test_block_user', false), ('test_block_user', false);
-- SELECT rolname, rolcanlogin FROM pg_roles WHERE rolname = 'test_block_user';   -- rolcanlogin = false
-- DROP ROLE test_block_user;  DELETE FROM login_attempts WHERE username = 'test_block_user';
