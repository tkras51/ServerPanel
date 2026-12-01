package me.thomas.serverpanel.config;

import me.thomas.serverpanel.auth.UserRepository;
import org.springframework.core.io.ClassPathResource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * Prepares the on-disk layout, applies the schema and makes sure there is an account to log
 * in with on a brand new installation.
 */
/**
 * Ordered first: nothing else may touch the database until the data directory exists, the
 * schema is applied and the first administrator has been created.
 */
@Component
@Order(0)
public class Bootstrap implements ApplicationRunner {

    private static final Logger LOG = Logger.getLogger(Bootstrap.class.getName());

    private final DataSource dataSource;
    private final AppProperties properties;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final boolean alreadySeeded;

    public Bootstrap(DataSource dataSource, AppProperties properties, UserRepository users,
                     PasswordEncoder passwordEncoder, @Value("${spring.datasource.url:}") String datasourceUrl) {
        this.dataSource = dataSource;
        this.properties = properties;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        // Integration tests point the datasource at a throwaway file and seed their own users.
        this.alreadySeeded = datasourceUrl.contains("unseeded");
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Path data = Path.of(properties.getDataDir()).toAbsolutePath().normalize();
        Path servers = Path.of(properties.getServersDir()).toAbsolutePath().normalize();
        Files.createDirectories(data);
        Files.createDirectories(data.resolve("logs"));
        Files.createDirectories(data.resolve("backups"));
        Files.createDirectories(servers);

        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);

        if (!alreadySeeded && users.count() == 0) {
            seedAdmin(data);
        }
    }

    private void seedAdmin(Path data) throws Exception {
        String username = "admin";
        String password = properties.getAdminPassword();
        boolean generated = password == null || password.isBlank();
        if (generated) {
            byte[] random = new byte[18];
            new SecureRandom().nextBytes(random);
            password = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        }
        users.insert(username, passwordEncoder.encode(password), me.thomas.serverpanel.auth.Role.ADMIN,
                java.time.Instant.now());

        if (generated) {
            Path file = data.resolve("initial-admin-password.txt");
            Files.writeString(file, password + System.lineSeparator());
            try {
                Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException | IOException ignored) {
                // Windows and other non-POSIX file systems have no Unix mode bits; the file
                // inherits the ACL of the data directory instead.
            }
            LOG.warning(String.format(Locale.ROOT,
                    "Created the initial admin account. Password written to %s and must be changed after login.",
                    file));
        } else {
            LOG.info("Created the initial admin account from serverpanel.admin-password.");
        }
    }
}
