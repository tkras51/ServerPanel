package me.thomas.serverpanel.server;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class ServerRepository {

    private static final RowMapper<ServerInstance> MAPPER = (rs, row) -> new ServerInstance(
            rs.getLong("id"),
            rs.getString("name"),
            ServerType.valueOf(rs.getString("type")),
            rs.getString("directory"),
            rs.getString("jar_file"),
            rs.getString("java_args"),
            rs.getInt("memory_mb"),
            rs.getInt("port"),
            rs.getInt("auto_start") == 1,
            Instant.parse(rs.getString("created_at")));

    private final JdbcTemplate jdbc;

    public ServerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ServerInstance> findAll() {
        return jdbc.query("SELECT * FROM servers ORDER BY name COLLATE NOCASE", MAPPER);
    }

    public Optional<ServerInstance> findById(long id) {
        return jdbc.query("SELECT * FROM servers WHERE id = ?", MAPPER, id).stream().findFirst();
    }

    public Optional<ServerInstance> findByName(String name) {
        return jdbc.query("SELECT * FROM servers WHERE name = ? COLLATE NOCASE", MAPPER, name).stream().findFirst();
    }

    public List<ServerInstance> findAutoStart() {
        return jdbc.query("SELECT * FROM servers WHERE auto_start = 1 ORDER BY name COLLATE NOCASE", MAPPER);
    }

    public long insert(String name, ServerType type, String directory, String jarFile, String javaArgs,
                       int memoryMb, int port, boolean autoStart, Instant createdAt) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO servers (name, type, directory, jar_file, java_args, memory_mb, port, auto_start, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            ps.setString(2, type.name());
            ps.setString(3, directory);
            ps.setString(4, jarFile);
            ps.setString(5, javaArgs);
            ps.setInt(6, memoryMb);
            ps.setInt(7, port);
            ps.setInt(8, autoStart ? 1 : 0);
            ps.setString(9, createdAt.toString());
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("SQLite did not return an id for the new server");
        }
        return key.longValue();
    }

    public void update(ServerInstance instance) {
        jdbc.update("""
                        UPDATE servers SET jar_file = ?, java_args = ?, memory_mb = ?, port = ?, auto_start = ?
                        WHERE id = ?
                        """,
                instance.jarFile(), instance.javaArgs(), instance.memoryMb(), instance.port(),
                instance.autoStart() ? 1 : 0, instance.id());
    }

    public void delete(long id) {
        jdbc.update("DELETE FROM servers WHERE id = ?", id);
    }
}
