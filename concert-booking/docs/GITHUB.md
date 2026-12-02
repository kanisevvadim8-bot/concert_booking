# Как выложить проект на GitHub

Нужны: аккаунт на https://github.com и установленный Git (https://git-scm.com/downloads).
Проверка: `git --version` в терминале.

## Способ 1. Через IntelliJ IDEA (без командной строки)

1. Откройте проект. Меню **Git → Create Git Repository…** → выберите корень проекта → OK.
2. Откройте вкладку **Commit** (Alt+0). Поставьте галочки у всех файлов (папок `target/` и `.idea/` в списке быть не должно, их исключает `.gitignore`).
3. В поле сообщения напишите `Касса: сайт бронирования билетов (Java + PostgreSQL)` → **Commit**.
4. Меню **Git → GitHub → Share Project on GitHub**. Если IDE просит войти: **Log In via GitHub** или токен.
5. Имя репозитория: `concert-booking`. Visibility: **Public** (или Private, если преподаватель получит доступ приглашением). Нажмите **Share**.
6. Через несколько секунд репозиторий откроется на GitHub: ссылка вида `https://github.com/ВАШ_ЛОГИН/concert-booking`.

## Способ 2. Через командную строку

1. На GitHub: **+ → New repository**, имя `concert-booking`, без галочек «Add README / .gitignore / license» (они уже есть в проекте). **Create repository**.
2. В папке проекта:

```bash
git config --global user.name  "Фамилия Имя"
git config --global user.email "ваша_почта@пример.ru"
git init -b main
git add .
git commit -m "Касса: сайт бронирования билетов (Java + PostgreSQL)"
git remote add origin https://github.com/ВАШ_ЛОГИН/concert-booking.git
git push -u origin main
```

3. При запросе пароля вводится **не пароль от аккаунта, а токен**: GitHub → Settings → Developer settings → Personal access tokens → Tokens (classic) → Generate new token, галочка `repo`. Токен скопируйте и вставьте вместо пароля.

## Проверка

- Откройте ссылку на репозиторий: должен отображаться `README.md` со скриншотом и инструкцией.
- Убедитесь, что в репозитории **нет пароля**: он нигде не хранится в коде, только в переменных окружения. В файлах `.run/*.run.xml` стоит заглушка `ЗАМЕНИТЕ_ПАРОЛЬ`. Свой настоящий пароль в них не вписывайте перед коммитом (либо добавьте `.run/` в `.gitignore`).

## Дальнейшие изменения

```bash
git add .
git commit -m "Что изменено"
git push
```

## Частые проблемы

| Сообщение | Что делать |
|---|---|
| `Authentication failed` | вставили пароль вместо токена: создайте токен (см. выше) |
| `remote origin already exists` | `git remote set-url origin https://github.com/ВАШ_ЛОГИН/concert-booking.git` |
| `rejected … fetch first` | на GitHub создан README: `git pull --rebase origin main`, затем `git push` |
| В списке коммита видна папка `target/` | проверьте, что `.gitignore` лежит в корне; затем `git rm -r --cached target` |
