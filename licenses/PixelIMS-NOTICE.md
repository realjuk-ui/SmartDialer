# Pixel IMS integration

Upstream: https://github.com/kyujin-cho/pixel-volte-patch

Imported baseline: **1.3.2**, commit `0b4b5fef31e4e4904eece60bdb360ea3111ac3aa` (latest patch in the requested 1.3 series).

License: GNU GPL version 3. The complete upstream license is included as `PixelIMS-GPL-3.0.txt`. Copyright and licensing of the upstream work remain with its original authors and contributors. The adapted source is supplied with the Smart Dialer source distribution; GPL requirements apply to redistribution of the adapted work.

Adapted files:

- `app/src/main/kotlin/kr/smartdialer/app/ims/PixelImsBrokerInstrumentation.kt`, based on upstream `BrokerInstrumentation.kt`.
- `platform/src/main/kotlin/kr/smartdialer/platform/shizuku/ImsConfigBroker.kt`, based on upstream `Moder.kt` broker startup and instrumentation flow.

Modifications made on 2026-11-30: Smart Dialer package/class names; compatibility with both embedded and external permission servers; delegation restricted to MODIFY_PHONE_STATE and READ_PRIVILEGED_PHONE_STATE; existing IMS key allowlist; temporary-only overrides; callback/timeout/actual-value verification; framework-only ResultReceiver transport; explicit error reporting and permission cleanup. Unrelated Pixel IMS UI, icons and expert settings were not imported.

HiddenApiBypass **6.1** uses the Apache-2.0 license: https://github.com/LSPosed/AndroidHiddenApiBypass. The broker restricts the exemption prefix to CarrierConfigManager. Android framework permissions are still required.
