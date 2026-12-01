# ServerPanel

A self-hosted control panel for Minecraft servers. It manages multiple instances — Paper, Spigot,
Folia and Fabric — from one web interface: start and stop them, watch the console, run commands,
edit files, deploy plugins, take backups and monitor CPU, memory, players, uptime and TPS.

**Runs on Windows, Linux and macOS.** The same jar is used on every platform; there is nothing
native to compile and no platform-specific installer.

Built with Java 21, Spring Boot, Maven, SQLite and plain JavaScript.

## Features

- **Process management** — asynchronous start, graceful `stop`, restart and force-kill. Each server
  runs as its own JVM in its own directory, and a per-process exit watcher turns an unexpected
  death into a visible `CRASHED` state instead of a server that quietly looks stopped.
- **Live console** — an authenticated WebSocket streams stdout/stderr, player joins and leaves, and
  startup progress. Commands typed in the console go straight to the process's stdin, which works
  the same on Windows and Linux.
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

## Platform support

| Platform | Status | Notes |
| --- | --- | --- |
| Windows 10 / 11, Server 2016+ | Supported | Built and tested on `windows-latest`. Per-server memory is read with `tasklist`. |
| Linux (x86_64, arm64) | Supported | Built and tested on `ubuntu-latest`. Per-server memory is read from `/proc`. |
| macOS 13+ | Supported | Per-server memory is read with `ps`. |

Everything the panel does — launching servers, the console, files, backups, monitoring — is
implemented with Java APIs or tools that ship with the operating system, so behaviours match across
platforms. Both systems are exercised by CI on every push (see [Testing](#testing)).

## Requirements

| Requirement | Windows | Linux |
| --- | --- | --- |
| Java runtime | 21 or newer, on `PATH` or via `SERVERPANEL_JAVA` | 21 or newer, on `PATH` or via `SERVERPANEL_JAVA` |
| Build tools (only to build) | JDK 21; the bundled `mvnw.cmd` fetches Maven | JDK 21; the bundled `./mvnw` fetches Maven |
| Minecraft server jars | Paper, Spigot, Folia or Fabric, downloaded by you | same |

The panel does not download server jars and does not bundle Java.

## Download and run

Grab the jar from [Releases](https://github.com/tkras51/ServerPanel/releases) — it is identical for
every platform.

### Windows (PowerShell)

```powershell
New-Item -ItemType Directory -Force C:\ServerPanel | Out-Null
Set-Location C:\ServerPanel

Invoke-WebRequest `
  -Uri https://github.com/tkras51/ServerPanel/releases/latest/download/serverpanel-1.0.0.jar `
  -OutFile serverpanel-1.0.0.jar

$env:SERVERPANEL_ADMIN_PASSWORD = 'choose-a-long-password'
java -jar serverpanel-1.0.0.jar
```

### Linux (bash)

```bash
mkdir -p ~/serverpanel && cd ~/serverpanel
curl -fsSLO https://github.com/tkras51/ServerPanel/releases/latest/download/serverpanel-1.0.0.jar
SERVERPANEL_ADMIN_PASSWORD='choose-a-long-password' java -jar serverpanel-1.0.0.jar
```

Then open <http://localhost:8080> in a browser.

### Build from source

```bash
git clone https://github.com/tkras51/ServerPanel.git
cd ServerPanel

./mvnw package          # Linux, macOS, and Windows Git Bash
mvnw.cmd package        # Windows cmd.exe / PowerShell
```

The runnable jar lands in `target/serverpanel-1.0.0.jar`.

### First start

On first start the panel creates `data/`, applies the SQLite schema and seeds an `admin` account,
then logs the URL to open:

- With `SERVERPANEL_ADMIN_PASSWORD` set, that is the admin password.
- Without it, a random password is generated and written once to
  `data/initial-admin-password.txt` (mode `600` on Linux and macOS; on Windows the file inherits the
  folder's ACL).

Then:

1. Sign in as `admin` and change the password (the panel signs you out afterwards).
2. Create a server — this makes `servers/<name>/` with `eula.txt`, `server.properties` and a
   `plugins/` folder.
3. Upload the server jar (Files tab) using the jar name configured on the instance.
4. Press **Start** and watch the console.

The panel writes `eula=true` for a new instance. Launching a server means you accept the
[Minecraft EULA](https://aka.ms/MinecraftEULA).

## Configuration

Everything lives under `serverpanel.*` in `application.yml`, overridable with environment variables
on every platform.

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

Relative paths are resolved against the working directory the panel was started in, and absolute
paths work on both platforms (`C:\ServerPanel\data` or `/opt/serverpanel/data`).

### Setting environment variables

| Shell | Temporary (this session) | Persistent |
| --- | --- | --- |
| PowerShell | `$env:SERVERPANEL_PORT = '9090'` | `setx SERVERPANEL_PORT 9090` |
| `cmd.exe` | `set SERVERPANEL_PORT=9090` | `setx SERVERPANEL_PORT 9090` |
| bash / zsh | `export SERVERPANEL_PORT=9090` | add the `export` line to `~/.bashrc` |

### Choosing the JVM that launches servers

The panel runs each Minecraft server with `serverpanel.java-command`. By default that is `java` from
`PATH`; point it at a specific JDK when you keep several installed:

```powershell
# Windows
$env:SERVERPANEL_JAVA = 'C:\Program Files\Eclipse Adoptium\jdk-21\bin\java.exe'
```

```bash
# Linux / macOS
export SERVERPANEL_JAVA=/usr/lib/jvm/java-21-openjdk/bin/java
```

## Running permanently

### Linux — systemd

```ini
# /etc/systemd/system/serverpanel.service
[Unit]
Description=ServerPanel
After=network-online.target
Wants=network-online.target

[Service]
User=minecraft
WorkingDirectory=/opt/serverpanel
Environment=SERVERPANEL_PORT=8080
Environment=SERVERPANEL_DATA_DIR=/opt/serverpanel/data
Environment=SERVERPANEL_SERVERS_DIR=/opt/serverpanel/servers
ExecStart=/usr/bin/java -Xmx512m -jar /opt/serverpanel/serverpanel-1.0.0.jar
Restart=on-failure
KillSignal=SIGTERM
TimeoutStopSec=60

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now serverpanel
journalctl -u serverpanel -f
```

`TimeoutStopSec` is deliberately longer than `serverpanel.stop-timeout` so managed servers still
get their graceful shutdown when the service stops.

### Windows — Scheduled Task

`javaw.exe` starts the panel without leaving a console window open:

```powershell
$action = New-ScheduledTaskAction `
  -Execute 'C:\Program Files\Eclipse Adoptium\jdk-21\bin\javaw.exe' `
  -Argument '-jar C:\ServerPanel\serverpanel-1.0.0.jar' `
  -WorkingDirectory 'C:\ServerPanel'

$trigger  = New-ScheduledTaskTrigger -AtStartup
$settings = New-ScheduledTaskSettingsSet -StartWhenAvailable `
  -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1) `
  -ExecutionTimeLimit ([TimeSpan]::Zero)

Register-ScheduledTask -TaskName 'ServerPanel' -Action $action -Trigger $trigger `
  -Settings $settings -RunLevel Highest -User 'SYSTEM'

Start-ScheduledTask -TaskName 'ServerPanel'
Get-ScheduledTask -TaskName 'ServerPanel' | Get-ScheduledTaskInfo
```

Set the environment variables for the task with
`[Environment]::SetEnvironmentVariable('SERVERPANEL_PORT','8080','Machine')` (machine-wide, so the
`SYSTEM` account sees them), or add them with `New-ScheduledTaskAction` arguments such as
`-Argument '-DSERVERPANEL_PORT=8080 -jar ...'`.

Alternatives that also work well: [NSSM](https://nssm.cc/) and [WinSW](https://github.com/winsw/winsw),
both of which register the jar as a real Windows service. Either way, point the service at the
folder that contains `data/` and `servers/` as its working directory.

### Firewall

| Platform | Command |
| --- | --- |
| Windows | `New-NetFirewallRule -DisplayName 'ServerPanel' -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow` |
| Linux (ufw) | `sudo ufw allow 8080/tcp` |
| Linux (firewalld) | `sudo firewall-cmd --add-port=8080/tcp --permanent && sudo firewall-cmd --reload` |

Minecraft servers need their own ports opened as well (`25565` by default).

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
cookie (or `Authorization: Bearer <token>` for scripts). The API is identical on every platform.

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

Example — PowerShell uses `curl.exe` (Windows ships it) and the same cookie jar:

```powershell
curl.exe -c cookies.txt -H 'Content-Type: application/json' `
  -d '{\"username\":\"admin\",\"password\":\"...\"}' http://localhost:8080/api/auth/login

curl.exe -b cookies.txt -H 'Content-Type: application/json' `
  -d '{\"name\":\"survival\",\"type\":\"PAPER\",\"memoryMb\":4096,\"port\":25565}' `
  http://localhost:8080/api/servers
```

```bash
# Linux / macOS
curl -c cookies.txt -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"..."}' http://localhost:8080/api/auth/login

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
├── platform    the small amount of OS-specific knowledge
├── process     process supervisor, log parsing, console hub, WebSocket handler
├── server      server instances, CRUD, REST controller
└── web         problem-details error handling, request logging filter
```

**Process lifecycle.** `ProcessManager` starts a JVM with `-Xms/-Xmx`, extra flags and
`-jar <jar> nogui`, then hands stdout to a reader on a virtual thread and registers an exit watcher.
`ServerStatus` moves `STOPPED → STARTING → RUNNING → STOPPING → STOPPED`, or to `CRASHED` when the
process dies without a stop being requested. A stop writes `stop` to stdin, waits `stop-timeout`,
then escalates to `destroy` and finally `destroyForcibly`. The same code path runs on Windows: the
JVM is located through `PATH` (or `SERVERPANEL_JAVA`), stdin line endings follow the platform and
process termination uses the JDK's cross-platform API.

**Memory per server.** Java has no portable API for another process's resident memory, so
`ProcessMetrics` asks the operating system: `/proc/<pid>/status` on Linux, `ps -o rss=` on macOS,
and `tasklist /FO CSV` on Windows. Each probe is best effort and reports `0` if a process exits
mid-sample or a tool is unavailable, so monitoring never breaks the scheduler.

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
including symlink checks on resolved paths, and accepts client paths written with either `/` or `\`.

## Security

- Passwords are BCrypt-hashed at cost 12; a missing username still costs a verification so login
  timing does not reveal which accounts exist.
- Session tokens are 256 bits from `SecureRandom`, stored server-side and revocable. They are sent as
  `httpOnly`, `SameSite=Lax` cookies and can be marked `Secure` with `serverpanel.secure-cookies`.
- Failed logins are throttled per client address (10 attempts per 5 minutes).
- Every `/api/**` route requires authentication; roles are enforced centrally.
- File operations are path-guarded against `..`, absolute paths (`/etc/passwd`, `C:\Windows\...`) and
  symlink escapes; the console WebSocket is same-origin only.
- Commands are length-limited and stripped of newlines before reaching the process.
- The generated admin password file is tightened to `600` where the file system has POSIX modes; on
  Windows it inherits the ACL of `data/`, so keep that directory restricted to the service account.
- Set `serverpanel.secure-cookies=true` and terminate TLS in front of the panel for any deployment
  that is not on localhost.

## Testing

```bash
./mvnw test      # Linux, macOS, Windows Git Bash
mvnw.cmd test    # Windows cmd.exe / PowerShell
```

20 tests cover log parsing, path-traversal and symlink rejection (including Windows-style absolute
paths), archive creation, the platform memory probe, and an end-to-end HTTP suite (authentication,
RBAC, server CRUD, file guards) against a temporary SQLite database.

CI (`.github/workflows/ci.yml`) runs `mvn verify` on **both `ubuntu-latest` and `windows-latest`** for
every push and pull request, and uploads the surefire reports and the runnable jar per platform.

## Project layout

```
pom.xml
mvnw, mvnw.cmd, .mvn/        Maven wrapper (POSIX script + Windows batch)
.gitattributes               line endings, so a Windows clone still runs ./mvnw
src/main/java/…              application
src/main/resources/
  application.yml            configuration
  schema.sql                 SQLite schema
  logback-spring.xml         structured console + rolling file logs
  static/                    index.html, css/app.css, js/app.js
src/test/java/…              unit and integration tests
.github/workflows/ci.yml     build pipeline (Linux + Windows)
```

## Troubleshooting

| Symptom | Cause and fix |
| --- | --- |
| `Could not start the server: Cannot run program "java"` | Java is not on the service's `PATH`. Set `SERVERPANEL_JAVA` to the full path of `java.exe` / `java`. |
| Panel starts, then a server exits immediately with code 1 | Usually a missing jar or a rejected EULA. Check the console tab; the panel writes `eula.txt` for new instances only. |
| Port already in use | Change `SERVERPANEL_PORT`, or pick a different `port` when creating the server. |
| Players cannot connect (Windows) | Allow the Minecraft port inbound: `New-NetFirewallRule ... -LocalPort 25565`. |
| Deleting a server fails on Windows | A file is still locked by a just-exited process. The panel waits for the process first; retry after a second. |
| Console shows `[ServerPanel]` lines but no server output | The jar is not a Minecraft server, or it crashed before printing. Check the log file under `data/logs`. |

## Limitations and next steps

- Backups are restore-less for now: archives are created, downloaded and deleted, but restoring
  requires stopping the server and unpacking by hand. Restore-in-place is the obvious next feature.
- Monitoring is per-process plus host totals. There is no historical time series yet; TPS comes from
  the console unless the server is on Paper with a TPS command.
- The panel speaks the vanilla console protocol. It does not RCON, so commands require a running
  process and a live stdin.
- Sessions are stored in SQLite; running several panel replicas against one database is supported by
  SQLite locking but not recommended past a single host.
