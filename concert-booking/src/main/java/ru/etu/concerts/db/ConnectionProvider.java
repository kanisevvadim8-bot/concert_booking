package ru.etu.concerts.db;

import java.sql.Connection;
import java.sql.SQLException;

public interface ConnectionProvider {
    Connection open() throws SQLException;
}
