# AI-assisted commit provenance

When an AI coding agent creates or materially changes a commit in this repository, it MUST add the provenance trailers below to the end of the commit message. Keep the human as the commit author unless the human explicitly requests otherwise.

Required trailers:

- `AI-Agent: <tool or agent name>`
- `AI-Model: <exact model identifier, or unknown>`
- `AI-Task: <short description of the requested task>`
- `AI-Changes: <short summary of the actual changes made>`

Optional trailer:

- `AI-Prompt-Summary: <brief, sanitized summary of the relevant instruction>`

Rules:

1. Report the actual tool and exact model only when the runtime exposes them. Never infer a model from writing style, repository settings, a GitHub username, or a commit author. Use `unknown` for unavailable details.
2. Summarize the task and actual changes concisely. Do not claim work that was not performed.
3. Do not put the full prompt, conversation transcript, private session URL, credentials, tokens, personal data, or other secrets in commit history. The prompt summary must be short and sanitized.
4. Include tests or verification in the normal commit body when relevant; do not claim tests passed unless they were run and passed.
5. Preserve the human's author and any legitimate existing attribution. Do not invent a `Co-authored-by` email address.
6. If multiple AI agents materially contribute, add one `AI-Agent` / `AI-Model` pair for each agent and describe their roles in `AI-Changes`.
7. These trailers are self-reported provenance, not cryptographic proof. GitHub may show who pushed a commit, but that does not establish which model or prompt was used.

Example:

```text
fix: correct universal JAR verification

The verifier now handles the class list safely.

AI-Agent: Codex
AI-Model: <exact runtime model, or unknown>
AI-Task: Fix the universal JAR verification failure
AI-Changes: Corrected shell parsing and verified the build script
AI-Prompt-Summary: Investigate and fix the verifier failure
```

If the agent cannot add commit trailers directly, it must say so clearly rather than silently omitting or fabricating provenance.
