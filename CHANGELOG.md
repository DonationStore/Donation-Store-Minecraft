# Changelog

The versions follow [Semantic Versioning](https://semver.org).

## 2.7.0

### Added
- Support for the UUIDs which Donation Store 2.6 uses as command and package IDs. Purchases from Donation Store 2.5, with
  numbers as IDs, keep working. An existing `purchase-queue.json` is kept.

### Changed
- `/ds status` shows `2.5 and 2.6` as the API protocol version.

### Fixed
- The GitHub release job no longer runs for the tags of GitLab, such as `velocity-v2.6.0`.

### Breaking
- None. Replace the jar and restart the server.
