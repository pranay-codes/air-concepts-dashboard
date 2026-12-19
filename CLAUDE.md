@AGENTS.md

## Claude Code notes
- Follow [UI-001](docs/ui-ux-design-specification.md#ui-001-interaction-standard) for all actions. Review shared Button and Link usage, semantic roles, busy states and responsive targets.
- Enter plan mode before implementing; leave it only once the plan meets Core rules.
- Compact between tasks if a session must continue; otherwise start the next task in a new session.
- Run the AGENTS.md review checklist when reviewing Codex's work.
- Use the Supabase MCP in read-only mode against the Test project only; never point it at Live.
