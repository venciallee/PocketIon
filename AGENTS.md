# PocketIon Engineering Guidelines

1. **Simple & Safe by Default**: Keep product flows, UI hierarchy, and code concise, clear, easy to understand, and fluid. Protect user credentials and remote host actions with least-privilege defaults, explicit confirmation for destructive actions, and transparent error states (never silent failures).
2. **Personal Open-Source Policy**: Never introduce employer/company names, corporate emails/domains, internal URLs/services, colleagues' names, or real work session data anywhere in code, tests, docs, commits, or PRs. Use personal Git identity only.
3. **Cross-Platform Parity**: Ship product/UX features on both iOS and Android in the same PR (`shared/` KMP first) unless explicitly scoped to one OS. When fixing a bug on one platform, audit and fix the sibling platform and `shared/` in the same PR.
4. **Protocol & Auth Safety**: Never invent Antigravity RPC method names or Protobuf field numbers from prose — verify against `specs/upstream-rpc-catalog.json` or live descriptors first. Never swallow `401`/`403` auth errors into empty states.
5. **Delivery Loop**: Branch off `origin/main` (never `--allow-unrelated-histories` — `main` was re-rooted to purge a leaked key). Run `./scripts/verify.py` and relevant platform unit tests, open a PR targeting `main`, and merge only when all required CI checks are green.
6. **Domain Skills**: Consult `.agents/skills/platform-native-ui/SKILL.md` for native iOS/Android UI/motion work and `.agents/skills/pocketion-reliability-perf/SKILL.md` for sync, caching, paging, retries, and scrolling work.
