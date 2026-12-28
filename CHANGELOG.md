# Changelog

The versions follow [Semantic Versioning](https://semver.org).

## 2.6.1

### Added
- Support for the UUIDs which Donation Store 2.6 uses as command and package IDs. Purchases from Donation Store 2.5, with
  numbers as IDs, keep working. An existing `purchase-queue.json` is kept.
- A command uses the variable choices of its own package, which Donation Store 2.6 sends with each command. Before, two
  packages in one payment with the same variable name both used the first choice.

### Changed
- `/ds status` shows `2.5 and 2.6` as the API protocol version.

### Fixed
- The GitHub release job no longer runs for the tags of GitLab, such as `velocity-v2.6.0`.

### Breaking
- None. Replace the jar and restart the server.
- Before you upgrade the webstore from 2.5 to 2.6, follow "Upgrading the webstore from 2.5 to 2.6" in the README.
  Otherwise some purchased commands can run twice.
