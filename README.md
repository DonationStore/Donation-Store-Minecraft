## Donation Store Minecraft
This is the official repo for the Donation Store (Java Based) Minecraft plugins. As of now the following servers are
supported:

- Spigot
- Bungeecord
- Velocity
- Sponge

Compared to the previous version of the plugin, it has been completely rewritten and modularised, so, where possible,
most of the functionality that is common across all the above plugins is in the common library.

#### Supported versions
| Plugin     | Tested with                                             | Java needed by the plugin |
|------------|---------------------------------------------------------|---------------------------|
| Bukkit     | Paper 1.8.8, 1.20.1, 1.20.4, 1.20.6, 1.21.1, 1.21.11, 26.4 | 8                      |
| BungeeCord | BungeeCord (current build), Waterfall 1.21 (both need Java 17) | 8                         |
| Velocity   | Velocity 3.5.1 and 4.4.1                                | 21                        |
| Sponge     | SpongeVanilla 1.20.6, 1.21.1, 1.21.4, 1.21.10, 1.21.11 and 26.4 (the last two are release candidates) | 21 |

Sponge for Minecraft 1.12.2 (API 7) and Velocity 3.4 and older are no longer supported. Use an older release of the plugin for those.

#### Bukkit: Spigot and Paper
The plugin supports Spigot and Paper 1.8.8 to 26.4, on the Java version which the server itself needs. Folia is not
supported. It is compiled against the Spigot 1.21.11 API, so anything newer than 1.8.8 must not be used without a check.

| Command                                    | Permission              | Who                  |
|--------------------------------------------|-------------------------|----------------------|
| `/ds`                                      | none                    | everyone             |
| `/ds help`                                 | `donationstore.help`    | players, console     |
| `/ds balance`                              | `donationstore.balance` | players              |
| `/ds code`                                 | `donationstore.code`    | players              |
| `/ds currency <player> <currency> <amount>`| `donationstore.currency`| players              |
| `/ds connect <secret_key> <api_location>`  | `donationstore.admin`   | console              |
| `/ds reload`                               | `donationstore.admin`   | players, console     |

`/donationstore` is an alias of `/ds`. Every permission is given to operators by default.

`plugins/Donation-Store-Bukkit/config.yml` is made on the first start, and explains its settings. `/ds connect` fills in
the connection, and can be used again to change it. Use `/ds reload` after editing the file by hand. When a command
fails, the player is only told so, and the server log has the details.

#### Moving from Sponge API 7
The Sponge plugin needs Sponge API 11 (Minecraft 1.20.6) or later. The old API 7 jar does not load on those servers, and
the new jar does not load on API 7. Replace the jar in `mods` when you move to the new server, and copy
`config/donationstore/config.conf` to keep the connection to your webstore.

To change the secret key or the webstore location on Sponge, run `/ds connect <secret_key> <webstore_api_location>` again
from the console. The old connection stays in use when the new one does not work.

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
connects it to a fake webstore, and checks that a purchased command runs exactly once. It needs Python 3.9 or later.

    python3 smoke-test/smoke_test.py bukkit --server paper-1.21.11.jar \
        --plugin bukkit/target/donation-store-bukkit-<version>.jar --accept-eula

#### Purchased commands which are not run
A purchased command is checked before it runs. It is rejected when:

- its id, its text, or a value for one of its placeholders is missing
- it contains a placeholder such as `{player}` which the webstore did not provide
- the command is longer than 32500 characters, or a value is longer than 256
- it contains a control character or a line break
- a value contains a placeholder, the username contains a space, or the UUID is malformed
- it needs an online player, and the webstore type is not `ON` or `OFF`

Only the values the command uses are checked. The console shows the id of the command and the reason, without the purchase
data. The command stays in the webstore queue, and runs on the first poll after it is fixed in the webstore. Other commands
are not held up. A command whose player is offline, or which does not exist on the server, is tried again on every poll.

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
- Any code added must have >= 90% unit test code coverage or else it will not be considered.
 