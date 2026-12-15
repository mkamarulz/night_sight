## Summary
<!-- Describe what this PR changes and why. Follow Conventional Commits for the PR title. -->

## Type of Change
- [ ] `feat`: New feature / CV stage / sensor plugin
- [ ] `fix`: Bug fix or device compatibility quirk
- [ ] `perf`: Latency / memory optimization
- [ ] `docs`: Documentation update
- [ ] `test`: Unit / Robolectric / Benchmark tests

## Checklist
- [ ] `./gradlew :app:testDebugUnitTest :benchmark:testDebugUnitTest` passes
- [ ] `./gradlew :app:lintDebug :app:assembleDebug` passes
- [ ] Missing sensors degrade gracefully without crashes
- [ ] No cloud upload or unrequested permissions added
- [ ] Updated `docs/` if sensors, models, or architecture changed
