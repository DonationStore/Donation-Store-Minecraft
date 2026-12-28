## Donation Store Minecraft
This is the official repo for the Donation Store (Java Based) Minecraft plugins. As of now the following servers are
supported:

- Spigot
- Bungeecord
- Velocity
- Sponge

Compared to the previous version of the plugin, it has been completely rewritten and modularised, so, where possible,
most of the functionality that is common across all the above plugins is in the common library.

#### Releases
GitLab (`donationstore/ds-minecraft`) releases each plugin on its own. When a push to `master` changes a plugin, `common` or
the build files, the job of that plugin builds and smoke tests it. It then releases it with the version in its `VERSION`
file, such as `bukkit/VERSION`. A release:

- adds the jar, its SBOM and `SHA256SUMS` to the GitLab package registry,
- uploads the jar to `downloads/plugins/<plugin>/` in the S3 bucket of the website,
- adds it to the license page of the website,
- creates the GitLab release and the tag `<plugin>-v<version>`.

Raise the version in `VERSION` in the same merge request as the change. A merge request fails when it changes a plugin
whose version is already released. A change to `common` changes all four plugins. The release job needs the CI/CD
variables `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY`, `PLUGIN_RELEASE_TOKEN` and `SITE_URL`.

#### Supported versions
| Plugin     | Tested with                                             | Java needed by the plugin |
|------------|---------------------------------------------------------|---------------------------|
| Bukkit     | Paper 1.8.8, 1.20.1, 1.20.4, 1.20.6, 1.21.1, 1.21.11, 26.4 | 8                      |
| BungeeCord | BungeeCord (current build), Waterfall 1.21 (both need Java 17) | 8                         |
| Velocity   | Velocity 3.5.1 and 4.4.1                                | 21                        |
| Sponge     | SpongeVanilla 1.20.6, 1.21.1, 1.21.4, 1.21.10, 1.21.11 and 26.4 (the last two are release candidates) | 21 |

Sponge for Minecraft 1.12.2 (API 7) and Velocity 3.4 and older are no longer supported. Use an older release of the plugin for those.

The plugins work with Donation Store 2.5, which uses numbers as IDs, and with 2.6, which uses UUIDs. Donation Store 2.6.0-beta5
cannot send its purchase queue. Use 2.6.0-beta6 or later.

#### Commands
| Command                                            | Permission               | Who             |
|----------------------------------------------------|--------------------------|-----------------|
| `/ds`                                              | none                     | everyone        |
| `/ds help`                                         | `donationstore.help`     | players, console |
| `/ds balance`                                      | `donationstore.balance`  | players         |
| `/ds code`                                         | `donationstore.code`     | players         |
| `/ds currency <player> <currency-code> <amount>`   | `donationstore.currency` | players, console |
| `/ds connect <secret-key> <webstore-api-location>` | `donationstore.admin`    | console         |
| `/ds status`                                       | `donationstore.admin`    | players, console |
| `/ds reload`                                       | `donationstore.admin`    | players, console |
| `/ds reset`                                        | `donationstore.admin`    | console         |

Run `/ds connect` again to change the connection. The old one stays in use when the new one does not work. A player has to
wait for their previous command to finish. When a command fails, the sender is only told so, and the server log has the
details.

#### Bukkit: Spigot and Paper
The plugin supports Spigot and Paper 1.8.8 to 26.4, on the Java version which the server itself needs. Folia is not
supported. It is compiled against the Spigot 1.21.11 API, so anything newer than 1.8.8 must not be used without a check.

`/donationstore` is an alias of `/ds`. Every permission is given to operators by default.

#### Configuration
The plugin creates `config.yml` (Bukkit, BungeeCord) or `config.conf` (Velocity, Sponge) in its folder on the first start.
Connect it to your webstore from the server console:

    ds connect <secret-key> <webstore-api-location>

| YAML key                | HOCON key               | Default | Allowed values                                          |
|-------------------------|-------------------------|---------|---------------------------------------------------------|
| `config_version`        | `config-version`        | 1       | Written by the plugin, do not change it                 |
| `secret_key`            | `secret-key`            | empty   | The key of your webstore                                |
| `webstore_api_location` | `webstore-api-location` | empty   | An `https://` address without user, query or fragment   |
| `queue_delay`           | `queue-delay`           | 180     | Seconds between two checks for purchases, 5 to 86400    |

A file of an older plugin version is converted on the first start. It keeps its key and API location, and gets an allowed
`queue_delay` when its own is not. In any other file, a value that is not allowed is left as it is. The plugin then logs which
value is wrong, and does not process purchases until you correct it and reload.

The console includes RCON, but not command blocks.

When `/ds connect` or `/ds reload` fails, the old settings stay in use. After a failed check for purchases, the plugin
doubles the delay up to 15 minutes, until a check succeeds.

##### Keeping the secret key safe
- On Linux and macOS the configuration file can only be read by the user that runs the server. On Windows, and on hosts
  where several customers share one user, you have to limit access to the plugin folder yourself.
- Copies of the old file, such as backups, still contain the old key. Replace the key when others may have read it.
- Many servers and hosting panels keep a history of console commands, which then contains the key from `/ds connect`. You
  can also write the key in the configuration file and use `/ds reload`.
- Plain `http://` is refused, because the key would be sent without encryption. To develop against a local webstore, start
  the server with `-Ddonationstore.allow-insecure-http=true`. The plugin logs a warning when it uses such an address.

#### Moving from Sponge API 7
The Sponge plugin needs Sponge API 11 (Minecraft 1.20.6) or later. The old API 7 jar does not load on those servers, and
the new jar does not load on API 7. Replace the jar in `mods` when you move to the new server, and copy
`config/donationstore/config.conf` to keep the connection to your webstore.

#### Building
You need JDK 21 or later and Maven. The plugins are written to `<module>/target/donation-store-<module>-<version>.jar`.

    mvn clean verify

This also checks the finished jars and the licenses of the bundled libraries. `<module>/target/bom.json` lists those
libraries.

Two builds of the same commit give identical jars when both use the same JDK major version. To compare them, run the
build twice and compare the output of `sha256sum */target/donation-store-*.jar`.

To change the version, edit `revision` and `project.build.outputTimestamp` in the root `pom.xml`. The jar names, plugin
descriptors and messages all use `revision`.

To check a plugin on a real server, download a server jar and run the smoke test. It starts the server with the plugin,
connects it to a fake webstore, and checks that a purchased command runs exactly once, also when the server is killed
before the webstore knows about it. It needs Python 3.9 or later.

    python3 smoke-test/smoke_test.py bukkit --server paper-1.21.11.jar \
        --plugin bukkit/target/donation-store-bukkit-<version>.jar --accept-eula

#### Purchased commands which are not run
A purchased command is checked before it runs. It is rejected when:

- its id is not a positive whole number or a UUID
- its text, or a value for one of its placeholders is missing
- it contains a placeholder such as `{player}` which the webstore did not provide
- the command is longer than 32500 characters, or a value is longer than 256
- it contains a control character or a line break
- a value contains a placeholder, the username contains a space, or the UUID is malformed
- it needs an online player, and the webstore type is not `ON` or `OFF`

Only the values the command uses are checked. The console shows the id of the command and the reason, without the purchase
data. The command stays in the webstore queue, and runs on the first poll after it is fixed in the webstore. Other commands
are not held up.

#### How purchased commands are run
The plugin asks the webstore for its pending commands, runs them, and then confirms the ones which ran. It keeps the state
of each pending command in `purchase-queue.json`, in the folder of its configuration file. Do not delete or edit that file
while the server is running, and do not delete it while commands are pending, or they can run twice.

| What happened to the command                         | State in the file | What the plugin does                                  |
|------------------------------------------------------|-------------------|-------------------------------------------------------|
| It was fetched, was rejected, or waits for its player | none              | Tries again on every poll                             |
| It is about to run                                   | `DISPATCHING`     | Runs it. After a crash it is not known if it ran, so it does not run again |
| It ran                                               | `SUCCEEDED`       | Confirms it to the webstore on every poll until that works |
| The server does not know it                          | `RETRY`           | Tries 12 times. It waits 1 minute, then 2, 4, 8 and so on |
| It threw an error, or all 12 attempts were used      | `FAILED`          | Does not run it again, and does not confirm it        |
| The webstore confirmed it, or stopped listing it     | removed           | Nothing. If the webstore lists it again, it runs again |

So a command runs at most once for each time the webstore sends it. Commands are tried in the order of the webstore. A
command which waits or fails does not hold up the ones after it.

The server log has a line with the command ID, the payment ID, the attempt and the ID of the poll for every command which
ran or failed. A command which is `FAILED`, or which was interrupted by a crash, stays pending in the webstore and is
reported again after each restart. To solve it, cancel the command in the webstore if the player did get the purchase. To
run it again, cancel it, wait until the plugin has polled, and then reinstate it.

##### Upgrading the webstore from 2.5 to 2.6
The upgrade gives every pending command a new ID, so the plugin no longer recognises the commands in
`purchase-queue.json`. A command which is `SUCCEEDED`, `DISPATCHING` or `FAILED` in that file at that moment runs again
after the upgrade. Commands which are `RETRY`, or not in the file, never started and are safe. Do this on every game server:

1. While the webstore is still on 2.5, wait until no command in the file is `SUCCEEDED`. The plugin removes such a command
   when the webstore confirms it.
2. For each command which is `DISPATCHING` or `FAILED`, check if the player got the purchase. If so, cancel the command in
   the webstore. If not, you can leave it, and it runs again after the upgrade.
3. Wait for the next poll, which removes the cancelled commands from the file. Then stop the game server.
4. Check the file again. If it has a new command in one of the three states, start the server and repeat these steps.
5. Upgrade the webstore, install version 2.6.1 or later of the plugin, and start the game server.

Limitations:

- The webstore API cannot reserve a command for one server. Two running servers with the same secret key both run it.
- The file is in the folder of the plugin. Restoring an old backup of it can run or hold back commands which were pending.
- BungeeCord does not tell plugins that a command threw an error. Such a command counts as run. The error is in the log.
- A command counts as run when the server has executed it. Work which another plugin does later cannot be seen.
- This is also true for a purchased `/ds currency`. It counts as run before the webstore has answered. The log shows when it fails.

To get a server jar, use `smoke-test/download_server.sh paper 1.21.11 server.jar`.

Every pull request is built with JDK 21 and 25. The plugins from that build then run the smoke test on the oldest and
newest supported version of each server. The list is in `.github/workflows/ci.yml`. Pushing a tag such as `v2.6.0` runs
the same checks and then drafts a GitHub release with the four plugins, their SBOMs and checksums.

#### Download
You can view the source code here, you can download it and build it yourself. If you would like a pre built version of
the plugin, you can download it from our website, or you can view our daily builds on Jenkins.

#### Support
If you would support with any of the code here or with your installation or license with Donation Store, please do not
use GitHub issues, contact us on our website.

#### Contribution & Pull Requests
If you want to contribute to this plugin, go ahead! We would love to see what you add. Fork the repo and open a PR
when you want. It will be reviewed whenever we have the chance by a developer. Please note that while Donation Store game
plugins are open source, the core Donation Store application is a product, meaning that this plugin (while not sold with the
main application), is needed to fulfill the abilities of the core app. By your PR being merged you agree to give us a
perpetual, royalty free irrevocable to use and relicense the code and even sell it on under any terms. 

##### Contribution Notes
Any pull requests that are opened must follow the following criteria in order to be considered for merging:

- The code will be analysed by Sonar. You can install Sonar Lint on IntelliJ. Use it before you submit.
- Any code added must have >= 90% unit test code coverage or else it will not be considered. The build fails when the
  branch coverage of a module drops below 80%.
 