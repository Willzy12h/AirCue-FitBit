# Contributor instructions

## Before editing

1. Read README.md, docs/HANDOVER.md, docs/ARCHITECTURE.md and the applicable nested AGENTS.md. Check the working tree and preserve unrelated edits.
2. Identify the current milestone and its acceptance checks. Use AirQ as the display name. Keep day and night layouts aligned.
3. Use synthetic inputs. Hardware validation, real notification or health access, device changes, installing a build, signing, release and external publication remain outside the current milestone. Future explicit owner instructions can advance the scope.
4. Keep cloud Site metadata and access credentials out of this repository. The studio is a local design reference. A change here does not update any hosted version.

## Safety and product requirements

- One owner-selected tracker. Never discover an alternative, infer ownership from a name, RSSI, model or bare address, or attach clients to unrelated devices. Unknown means stop.
- Respect existing pairing, authentication and Google Health. No extraction of private keys, proprietary code or records. Avoid background discovery and automatic reconnect loops.
- No text, sender, phone number, health data, notification key or device identifier in logs, screenshots, tests or crash reports. Never upload runtime data. Keep work profile events excluded.
- Quiet hours, permission revocation, stale items and unconfirmed results must survive refactoring. No automatic replay. A technical acknowledgement cannot establish a felt pulse.
- Preserve ordinary Android lifecycle rules. No undocumented Samsung hooks or blanket battery exemptions.
- Keep reusable logic in core. Do not copy protocol code or vendor binaries without documented provenance, licence review and approval of the hardware milestone.

## Toolchain and security

Owner preference is the latest secure, stable, compatible version wherever possible. Read docs/TOOLCHAIN.md. Keep Gradle 9.9.4 or a newer reviewed patch. Recheck upstream release notes, compatibility tables and advisories before every tooling change and initial Android build. Never silently fall back to a vulnerable version or disable verification. Pin actions by full SHA, verify tool downloads, review changes to checksums, scan direct, transitive and native dependencies and record coverage gaps. Do not auto-merge dependency changes or claim zero vulnerabilities.

Read [security checks](docs/SECURITY-CHECKS.md) before a dependency, workflow or release change. Run `python3 -B scripts/test_security_monitor.py` and check the live inventory. Review updated upstream notices before changing fingerprints. Require release gates from the actual Android checkout. Keep preview dependencies and the native experiment distinct from shipping code. Never auto-merge fixes or add signing credentials to CI.

## Working agreement

Add a failing case for changed behaviour, make the smallest coherent change and run bash scripts/check-pins.sh followed by ./gradlew --warning-mode=fail check. For UI work, inspect both themes in both narrow and wide layouts. Verify disabled states, cancellation and keyboard navigation. Update design notes when a screen changes. Record consequential choices under docs/decisions. Refresh docs/HANDOVER.md and docs/VERIFICATION.md with test evidence and remaining limits.

Keep repository permissions narrow. Branch from current main for a focused change and use the PR checklist if a remote exists. Do not sign, tag, publish or push unless within the user's authorised scope. Keep secrets, keystores, app exports, build output and raw device traces outside Git.
