package me.thomas.serverpanel;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Path;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PanelApiTest {

    /**
     * Scratch state lives under {@code target/} rather than a JUnit temp directory: SQLite keeps
     * {@code panel.db} mapped for the life of the context, and Windows refuses to delete a file
     * that is still open, which made the temp-directory cleanup fail the build.
     */
    private static final Path WORK = Path.of("target", "test-state", Long.toString(System.nanoTime()));

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("serverpanel.data-dir", () -> WORK.resolve("data").toString());
        registry.add("serverpanel.servers-dir", () -> WORK.resolve("servers").toString());
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + WORK.resolve("data/panel.db"));
        registry.add("logging.file.name", () -> WORK.resolve("data/logs/test.log").toString());
        registry.add("serverpanel.admin-password", () -> "test-password-123");
        registry.add("serverpanel.backup.enabled", () -> "false");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void rejectsAnonymousRequests() throws Exception {
        mockMvc.perform(get("/api/servers")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsBadCredentials() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", "admin", "password", "wrong-password"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logsInAndReturnsTheCurrentUser() throws Exception {
        Cookie session = login("admin", "test-password-123");
        mockMvc.perform(get("/api/auth/me").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("admin"))
                .andExpect(jsonPath("$.user.role").value("ADMIN"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist());
    }

    @Test
    void createsAndUpdatesAServer() throws Exception {
        Cookie session = login("admin", "test-password-123");

        MvcResult created = mockMvc.perform(post("/api/servers")
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "name", "lobby",
                                "type", "PAPER",
                                "memoryMb", 1024,
                                "port", 25566,
                                "jarFile", "server.jar",
                                "autoStart", false))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("lobby"))
                .andExpect(jsonPath("$.runtime.status").value("STOPPED"))
                .andReturn();

        long id = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/servers").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.servers[?(@.name=='lobby')]").exists());

        mockMvc.perform(patch("/api/servers/{id}", id)
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("memoryMb", 2048, "autoStart", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memoryMb").value(2048))
                .andExpect(jsonPath("$.autoStart").value(true));

        mockMvc.perform(get("/api/servers/{id}/files", id).cookie(session))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/servers/{id}", id).cookie(session))
                .andExpect(status().isNoContent());
    }

    @Test
    void rejectsPathTraversalInTheFileManager() throws Exception {
        Cookie session = login("admin", "test-password-123");
        long id = createServer(session, "files");

        mockMvc.perform(get("/api/servers/{id}/files", id)
                        .param("path", "../../etc")
                        .cookie(session))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/servers/{id}/files/content", id)
                        .param("path", "/etc/passwd")
                        .cookie(session))
                .andExpect(status().isBadRequest());
    }

    @Test
    void viewersCannotOperateServers() throws Exception {
        Cookie admin = login("admin", "test-password-123");
        long id = createServer(admin, "roles");

        mockMvc.perform(post("/api/users")
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", "viewer", "password", "viewer-password-1",
                                "role", "VIEWER"))))
                .andExpect(status().isCreated());

        Cookie viewer = login("viewer", "viewer-password-1");
        mockMvc.perform(post("/api/servers/{id}/start", id).cookie(viewer))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/servers").cookie(viewer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "nope", "type", "PAPER", "memoryMb", 1024, "port", 25565))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/servers").cookie(viewer))
                .andExpect(status().isOk());
    }

    private long createServer(Cookie session, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/servers")
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", name, "type", "PAPER", "memoryMb", 1024, "port", 25567))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        String header = result.getResponse().getHeader("Set-Cookie");
        String token = header.split(";", 2)[0].split("=", 2)[1];
        return new Cookie("sp_session", token);
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}
