package ru.etu.concerts.demo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * УЧЕБНАЯ ДЕМОНСТРАЦИЯ SQL-инъекции. Не входит в приложение и не подключается к сайту.
 * Метод findUnsafe собирает запрос конкатенацией, и ввод «' OR '1'='1» возвращает всех клиентов.
 * Метод findSafe (так сделано в ConcertDao) передаёт значение параметром, и тот же ввод ничего не находит.
 */
public class VulnerableClientDao {

    /** УЯЗВИМО: ввод пользователя становится частью SQL. */
    public List<String> findUnsafe(Connection c, String email) throws SQLException {
        String sql = "SELECT full_name FROM client WHERE email = '" + email + "'";
        List<String> out = new ArrayList<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) out.add(rs.getString(1));
        }
        return out;
    }

    /** БЕЗОПАСНО: PreparedStatement отправляет текст запроса и значение раздельно. */
    public List<String> findSafe(Connection c, String email) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT full_name FROM client WHERE email = ?")) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }
}
