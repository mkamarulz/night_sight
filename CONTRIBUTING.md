# Contributing to NightSight

Thank you for helping improve NightSight!

## Branching Strategy

We follow a **Trunk-Based + Feature Branch** workflow:
- `main`: Always buildable, tested, and release-ready. Protected branch requiring passing CI checks.
- `feat/<short-name>`: New CV algorithms, sensor plugins, or UI features.
- `fix/<short-name>`: Bug fixes and device-specific Camera2 quirks.
- `docs/<short-name>`: Documentation and benchmark updates.

---

## Conventional Commit Style

Please format all commit messages using [Conventional Commits](https://www.conventionalcommits.org/):

```text
<type>(<scope>): <short summary>
```

**Types**:
- `feat`: New user-facing feature or CV stage (e.g., `feat(vision): add Zero-DCE++ FP16 LiteRT runner`)
- `fix`: Bug fix (e.g., `fix(camera): clamp manual exposure time to sensor range`)
- `perf`: Latency or memory optimization (e.g., `perf(opencv): reuse Mat buffers across frames`)
- `refactor`: Code restructuring without behavior change
- `test`: Unit, Robolectric, or `:benchmark` tests
- `docs`: Markdown documentation updates
- `ci`: GitHub Actions workflow changes

---

## Local Verification Before Opening a PR

1. Run unit & Robolectric tests:
   ```bash
   ./gradlew :app:testDebugUnitTest :benchmark:testDebugUnitTest
   ```
2. Run Android Lint & Debug build:
   ```bash
   ./gradlew :app:lintDebug :app:assembleDebug
   ```
3. If you added a new sensor integration or fallback, update `docs/SENSORS.md` and add a unit test in `app/src/test/`.
