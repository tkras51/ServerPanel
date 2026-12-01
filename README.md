# ServerPanel

A self-hosted control panel for Minecraft servers. It manages multiple instances — Paper, Spigot,
Folia and Fabric — from one web interface: start and stop them, watch the console, run commands,
edit files, deploy plugins, take backups and monitor CPU, memory, players, uptime and TPS.

Built with Java 21, Spring Boot, Maven, SQLite and plain JavaScript.

## Features

- **Process management** — asynchronous start, graceful `stop`, restart and force-kill. Each server
  runs as its own JVM in its own directory, and a per-process exit watcher turns an unexpected
  death into a visible `CRASHED` state instead of a server that quietly looks stopped.
- **Live console** — an authenticated WebSocket streams stdout/stderr, player joins and leaves, and
  startup progress. Commands typed in the console go straight to the process's stdin.
- **Monitoring** — CPU usage, resident memory, player count, uptime, TPS and host-level CPU, memory
  and disk, sampled every two seconds and pushed to the dashboard.
- **File manager** — browse, edit text files, upload, download, rename, create directories and
  delete, all confined to the server's own directory.
- **Plugin deployment** — uploading to `plugins/` is the same file manager; the API also lists the
  deployed jars.
- **Backups** — zipped archives of a server directory, created on demand or on a schedule, stored
  outside the server directory, downloadable and prunable.
- **Multi-user security** — BCrypt password hashing, opaque session tokens in `httpOnly` cookies,
  login throttling and three roles.

## Requirements

- Java 21 or newer
- Maven 3.9+ (or use the bundled `./mvnw`)
- A Minecraft server jar to manage (the panel does not download one)

## Quick start

```bash
./mvnw package
java -jar target/serverpanel-1.0.0.jar
```

Open <http://localhost:8080>.

On first start the panel creates `data/`, applies the SQLite schema and seeds an `admin` account.
The password is generated and written once to `data/initial-admin-password.txt` (mode `0600`). To
choose it yourself, set `SERVERPANEL_ADMIN_PASSWORD` before the first start:

```bash
SERVERPANEL_ADMIN_PASSWORD='a-long-password' java -jar target/serverpanel-1.0.0.jar
```

Then:

1. Sign in as `admin` and change the password (the panel signs you out afterwards).
2. Create a server — this makes `servers/<name>/` with `eula.txt`, `server.properties` and a
   `plugins/` folder.
3. Upload the server jar (Files tab, or `curl`) as the jar name configured on the instance.
4. Press **Start** and watch the console.

The panel writes `eula=true` for a new instance. Launching a server means you accept the
[Minecraft EULA](https://aka.ms/MinecraftEULA).

## Configuration

Everything lives under `serverpanel.*` in `application.yml`, overridable with environment variables.

| Property | Env var | Default | Purpose |
| --- | --- | --- | --- |
| `server.port` | `SERVERPANEL_PORT` | `8080` | HTTP port |
| `serverpanel.data-dir` | `SERVERPANEL_DATA_DIR` | `data` | Panel state: database, logs, backups |
| `serverpanel.servers-dir` | `SERVERPANEL_SERVERS_DIR` | `servers` | Root of managed server directories |
| `serverpanel.java-command` | `SERVERPANEL_JAVA` | `java` | JVM binary used to launch servers |
| `serverpanel.admin-password` | `SERVERPANEL_ADMIN_PASSWORD` | *(generated)* | Seed password for the first admin |
| `serverpanel.session-ttl` | — | `7d` | Session lifetime |
| `serverpanel.stop-timeout` | — | `30s` | Grace period before a stop escalates to `destroy` |
| `serverpanel.startup-timeout` | — | `3m` | When to treat a silent start as running |
| `serverpanel.console-history` | — | `500` | Lines kept per running server |
| `serverpanel.secure-cookies` | — | `false` | Set `true` behind HTTPS |
| `serverpanel.backup.enabled` | — | `false` | Enable scheduled backups |
| `serverpanel.backup.interval` | — | `24h` | Minimum age before another automatic backup |
| `serverpanel.backup.retain` | — | `7` | Automatic backups kept per server |

The database defaults to `<data-dir>/panel.db`; override its location with `SERVERPANEL_DB_FILE`.

## Roles

| Role | May do |
| --- | --- |
| `VIEWER` | Read servers, console history and stats, download files and backups |
| `OPERATOR` | Everything above, plus create/edit servers, start/stop/restart/kill, send commands, edit files, create backups |
| `ADMIN` | Everything above, plus delete servers and manage panel users |

Role checks happen in one place: the `@RequireRole` annotation is read by `AuthInterceptor` before a
controller method runs, so a missing annotation cannot accidentally expose an endpoint.

## API

All responses are JSON; errors use RFC 7807 problem details. Authentication is the `sp_session`
cookie (or `Authorization: Bearer <token>` for scripts).

| Method | Path | Minimum role |
| --- | --- | --- |
| `POST` | `/api/auth/login` | — |
| `POST` | `/api/auth/logout` | any |
| `GET` | `/api/auth/me` | any |
| `POST` | `/api/auth/password` | any |
| `GET` | `/api/servers` | any |
| `POST` | `/api/servers` | `OPERATOR` |
| `GET` | `/api/servers/{id}` | any |
| `PATCH` | `/api/servers/{id}` | `OPERATOR` |
| `DELETE` | `/api/servers/{id}?deleteFiles=` | `ADMIN` |
| `POST` | `/api/servers/{id}/start` · `/stop` · `/restart` · `/kill` | `OPERATOR` |
| `GET` | `/api/servers/{id}/console?lines=` | any |
| `POST` | `/api/servers/{id}/command` | `OPERATOR` |
| `GET` | `/api/servers/{id}/stats` | any |
| `GET` | `/api/servers/{id}/files?path=` | any |
| `GET` | `/api/servers/{id}/files/content?path=` | any |
| `PUT` | `/api/servers/{id}/files/content` | `OPERATOR` |
| `POST` | `/api/servers/{id}/files/mkdir` · `/rename` · `/upload` | `OPERATOR` |
| `DELETE` | `/api/servers/{id}/files?path=` | `OPERATOR` |
| `GET` | `/api/servers/{id}/files/download?path=` | any |
| `GET` | `/api/servers/{id}/backups` | any |
| `POST` | `/api/servers/{id}/backups` | `OPERATOR` |
| `DELETE` | `/api/servers/{id}/backups/{name}` | `OPERATOR` |
| `GET` | `/api/servers/{id}/backups/{name}/download` | any |
| `GET` | `/api/system` | any |
| `GET` · `POST` · `PATCH` · `DELETE` | `/api/users` | `ADMIN` |
| `WS` | `/ws/console?serverId={id}` | any (cookie authenticated) |

Example:

```bash
curl -c cookies.txt -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"..."}' \
  http://localhost:8080/api/auth/login

curl -b cookies.txt -H 'Content-Type: application/json' \
  -d '{"name":"survival","type":"PAPER","memoryMb":4096,"port":25565}' \
  http://localhost:8080/api/servers
```

## How it works

```
src/main/java/me/thomas/serverpanel
├── auth        users, sessions, BCrypt, role interceptor, admin API
├── backup      zip archives, scheduled retention
├── config      typed properties, bootstrap, MVC/WebSocket wiring
├── files       path guard and sandboxed file operations
├── monitor     host CPU/memory/disk metrics
├── process     process supervisor, log parsing, console hub, WebSocket handler
├── server      server instances, CRUD, REST controller
└── web         problem-details error handling, request logging filter
```

**Process lifecycle.** `ProcessManager` starts a JVM with `-Xms/-Xmx`, extra flags and
`-jar <jar> nogui`, then hands stdout to a reader on a virtual thread and registers an exit
watcher. `ServerStatus` moves `STOPPED → STARTING → RUNNING → STOPPING → STOPPED`, or to `CRASHED`
when the process dies without a stop being requested. A stop writes `stop` to stdin, waits
`stop-timeout`, then escalates to `destroy` and finally `destroyForcibly`.

**Console.** `ConsoleHub` keeps the subscriber set per server and is the only writer to those
sessions, serialising each send because a Spring `WebSocketSession` cannot be written concurrently.
The handshake interceptor validates the session cookie; the handler accepts `command` messages only
from `OPERATOR` and above.

**Log parsing.** `LogParser` recognises join/leave lines, `There are X of a max of Y players online`,
`TPS from last 1m, 5m, 15m: …` and `Done (x.xxxs)!`. Chat lines are ignored so a player cannot fake a
join by typing it.

**Storage.** SQLite in WAL mode through `JdbcTemplate`, with `users`, `sessions` and `servers` tables
created idempotently on startup. Server directories are resolved by `ServerPaths`, which refuses any
path that escapes the managed root; the file manager applies the same rule to every request,
including symlink checks on resolved paths.

## Security

- Passwords are BCrypt-hashed at cost 12; a missing username still costs a verification so login
  timing does not reveal which accounts exist.
- Session tokens are 256 bits from `SecureRandom`, stored server-side and revocable. They are sent as
  `httpOnly`, `SameSite=Lax` cookies and can be marked `Secure` with `serverpanel.secure-cookies`.
- Failed logins are throttled per client address (10 attempts per 5 minutes).
- Every `/api/**` route requires authentication; roles are enforced centrally.
- File operations are path-guarded against `..`, absolute paths and symlink escapes; the console
  WebSocket is same-origin only.
- Commands are length-limited and stripped of newlines before reaching the process.
- Set `serverpanel.secure-cookies=true` and terminate TLS in front of the panel for any deployment
  that is not on localhost.

## Testing

```bash
./mvnw test
```

18 tests cover log parsing, path-traversal and symlink rejection, archive creation, and an
end-to-end HTTP suite (authentication, RBAC, server CRUD, file guards) against a temporary SQLite
database.

CI (`.github/workflows/ci.yml`) runs `mvn verify` on Java 21 for every push and pull request, and
uploads the surefire reports and the runnable jar.

## Project layout

```
pom.xml
mvnw, mvnw.cmd, .mvn/        Maven wrapper
src/main/java/…              application
src/main/resources/
  application.yml            configuration
  schema.sql                 SQLite schema
  logback-spring.xml         structured console + rolling file logs
  static/                    index.html, css/app.css, js/app.js
src/test/java/…              unit and integration tests
.github/workflows/ci.yml     build pipeline
```

## Limitations and next steps

- Backups are restore-less for now: archives are created, downloaded and deleted, but restoring
  requires stopping the server and unpacking by hand. Restore-in-place is the obvious next feature.
- Monitoring is per-process plus host totals. There is no historical time series yet; TPS comes from
  the console unless the server is on Paper with a TPS command.
- The panel speaks the vanilla console protocol. It does not RCON, so commands require a running
  process and a live stdin.
- Sessions are stored in SQLite; running several panel replicas against one database is supported by
  SQLite locking but not recommended past a single host.
