-- Все SQL-запросы приложения. Только параметры (?), конкатенации строк нет нигде.
-- Формат: строка "-- name: <имя>" и далее текст запроса до следующего имени.

-- name: concerts.list
SELECT c.id_concert, a.name AS artist, a.genre, v.name AS venue, v.city, c.concert_date,
       COALESCE(MIN(sc.price), 0) AS price_from,
       COALESCE(SUM(sc.seats_total), 0) AS seats_total,
       (SELECT COUNT(*)
          FROM ticket t
          JOIN seat_category s2 ON s2.id_category = t.id_category
         WHERE s2.id_concert = c.id_concert) AS seats_taken
  FROM concert c
  JOIN artist a ON a.id_artist = c.id_artist
  JOIN venue v ON v.id_venue = c.id_venue
  LEFT JOIN seat_category sc ON sc.id_concert = c.id_concert
 GROUP BY c.id_concert, a.name, a.genre, v.name, v.city, c.concert_date
 ORDER BY c.concert_date, c.id_concert

-- name: concerts.one
SELECT c.id_concert, a.name AS artist, a.genre, v.name AS venue, v.city, v.capacity, c.concert_date
  FROM concert c
  JOIN artist a ON a.id_artist = c.id_artist
  JOIN venue v ON v.id_venue = c.id_venue
 WHERE c.id_concert = ?

-- name: categories.byConcert
SELECT sc.id_category, sc.name, sc.price, sc.seats_total,
       (SELECT COUNT(*) FROM ticket t WHERE t.id_category = sc.id_category) AS seats_taken
  FROM seat_category sc
 WHERE sc.id_concert = ?
 ORDER BY sc.price DESC, sc.id_category

-- name: seats.byConcert
SELECT t.id_category, t.row_num, t.seat_num, b.id_booking, b.status
  FROM ticket t
  JOIN seat_category sc ON sc.id_category = t.id_category
  JOIN booking b ON b.id_booking = t.id_booking
 WHERE sc.id_concert = ?
 ORDER BY t.id_category, t.row_num, t.seat_num

-- name: category.byId
SELECT id_category, id_concert, name, price, seats_total
  FROM seat_category
 WHERE id_category = ?

-- name: clients.search
SELECT cl.id_client, cl.full_name, cl.email, cl.phone,
       (SELECT COUNT(*) FROM booking b WHERE b.id_client = cl.id_client) AS bookings
  FROM client cl
 WHERE (? = '' OR LOWER(cl.full_name) LIKE LOWER(?) ESCAPE '\' OR LOWER(cl.email) LIKE LOWER(?) ESCAPE '\')
 ORDER BY cl.full_name, cl.id_client
 LIMIT 200

-- name: clients.insert
INSERT INTO client (full_name, email, phone) VALUES (?, ?, ?) RETURNING id_client

-- name: clients.exists
SELECT id_client, full_name FROM client WHERE id_client = ?

-- name: clients.tickets
SELECT b.id_booking, b.status, b.booking_date, a.name AS artist, v.name AS venue, c.concert_date,
       sc.name AS category, t.row_num, t.seat_num, sc.price
  FROM booking b
  JOIN ticket t ON t.id_booking = b.id_booking
  JOIN seat_category sc ON sc.id_category = t.id_category
  JOIN concert c ON c.id_concert = b.id_concert
  JOIN artist a ON a.id_artist = c.id_artist
  JOIN venue v ON v.id_venue = c.id_venue
 WHERE b.id_client = ?
 ORDER BY b.id_booking, t.row_num, t.seat_num

-- name: bookings.list
SELECT b.id_booking, b.booking_date, b.status,
       cl.id_client, cl.full_name, cl.email,
       c.id_concert, a.name AS artist, v.name AS venue, c.concert_date,
       COALESCE((SELECT SUM(sc.price)
                   FROM ticket t
                   JOIN seat_category sc ON sc.id_category = t.id_category
                  WHERE t.id_booking = b.id_booking), 0) AS amount,
       (SELECT COUNT(*) FROM ticket t WHERE t.id_booking = b.id_booking) AS tickets
  FROM booking b
  JOIN client cl ON cl.id_client = b.id_client
  JOIN concert c ON c.id_concert = b.id_concert
  JOIN artist a ON a.id_artist = c.id_artist
  JOIN venue v ON v.id_venue = c.id_venue
 WHERE (? = '' OR b.status = ?)
   AND (? = '' OR LOWER(cl.full_name) LIKE LOWER(?) ESCAPE '\' OR LOWER(cl.email) LIKE LOWER(?) ESCAPE '\')
 ORDER BY b.id_booking DESC
 LIMIT 200

-- name: bookings.seats
SELECT t.id_booking, sc.name AS category, t.row_num, t.seat_num
  FROM ticket t
  JOIN seat_category sc ON sc.id_category = t.id_category
 WHERE t.id_booking IN (%IN%)
 ORDER BY t.id_booking, t.row_num, t.seat_num

-- name: booking.lock
SELECT status FROM booking WHERE id_booking = ? FOR UPDATE

-- name: booking.amount
SELECT COALESCE(SUM(sc.price), 0) AS amount, COUNT(*) AS tickets
  FROM ticket t
  JOIN seat_category sc ON sc.id_category = t.id_category
 WHERE t.id_booking = ?

-- name: booking.status
SELECT status FROM booking WHERE id_booking = ?

-- name: booking.create
CALL book_ticket(?, ?, ?, ?, ?)

-- name: booking.byTicket
SELECT id_booking FROM ticket WHERE id_category = ? AND row_num = ? AND seat_num = ?

-- name: ticket.insert
INSERT INTO ticket (id_booking, id_category, row_num, seat_num) VALUES (?, ?, ?, ?)

-- name: payment.insert
INSERT INTO payment (id_booking, amount) VALUES (?, ?)

-- name: booking.cancel
UPDATE booking SET status = 'cancelled' WHERE id_booking = ? AND status = 'new'

-- name: report.revenue
SELECT c.id_concert, a.name AS artist, v.name AS venue, c.concert_date,
       COALESCE(r.paid_bookings, 0) AS paid_bookings,
       COALESCE(r.tickets, 0) AS tickets,
       COALESCE(r.revenue, 0) AS revenue,
       COALESCE(cap.seats_total, 0) AS seats_total
  FROM concert c
  JOIN artist a ON a.id_artist = c.id_artist
  JOIN venue v ON v.id_venue = c.id_venue
  LEFT JOIN (SELECT b.id_concert,
                    COUNT(DISTINCT b.id_booking) AS paid_bookings,
                    COUNT(t.id_ticket) AS tickets,
                    SUM(sc.price) AS revenue
               FROM booking b
               JOIN ticket t ON t.id_booking = b.id_booking
               JOIN seat_category sc ON sc.id_category = t.id_category
              WHERE b.status = 'paid'
              GROUP BY b.id_concert) r ON r.id_concert = c.id_concert
  LEFT JOIN (SELECT id_concert, SUM(seats_total) AS seats_total
               FROM seat_category
              GROUP BY id_concert) cap ON cap.id_concert = c.id_concert
 ORDER BY c.concert_date, c.id_concert

-- name: report.payments
SELECT COALESCE(SUM(amount), 0) AS total, COUNT(*) AS payments FROM payment

-- name: report.statuses
SELECT status, COUNT(*) AS n FROM booking GROUP BY status ORDER BY status

-- name: db.info
SELECT version() AS version, current_user AS db_user, current_database() AS db_name
