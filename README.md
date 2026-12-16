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
| Velocity   | Velocity 3.5.1 and 4.4.1                                | 17                        |
| Sponge     | SpongeVanilla 1.20.6, 1.21.1, 1.21.4, 1.21.10, 1.21.11  | 21                        |

Sponge for Minecraft 1.12.2 (API 7) and Velocity 1.x are no longer supported. Use an older release of the plugin for those.

#### Building
You need JDK 21 or later and Maven. The plugins are written to `<module>/target/donation-store-<module>-<version>.jar`.

    mvn clean package

To check a plugin on a real server, download a server jar and run the smoke test. It starts the server with the plugin,
connects it to a fake webstore, and checks that a purchased command runs exactly once. It needs Python 3.9 or later.

    python3 smoke-test/smoke_test.py bukkit --server paper-1.21.11.jar \
        --plugin bukkit/target/donation-store-bukkit-2.3.jar --accept-eula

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
 