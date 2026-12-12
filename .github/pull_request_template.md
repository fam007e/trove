## Summary
<!-- Briefly describe what this PR does and why. -->

## Type of Change
- [ ] `feat`: New feature
- [ ] `fix`: Bug fix or data-safety/security hardening
- [ ] `refactor`: Code change without behavior change
- [ ] `build` / `ci` / `docs` / `test`: Tooling, docs, or tests

## Checklist
- [ ] PR title follows Conventional Commits (`type(scope): description` or `type: description`)
- [ ] Relevant unit tests added/updated and passing (`./gradlew test`)
- [ ] No hardcoded credentials, keystores, or unencrypted secrets
- [ ] Cross-module boundaries use `FileItem` / `Result<T>` without leaking concrete types
- [ ] F-Droid / reproducible build impact considered (if touching `app/build.gradle.kts`, manifests, or dependencies)
