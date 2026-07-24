# AGENTS.md

Before starting any task, read:

1. `docs/PROJECT_CORE.md`
2. `docs/线架系统功能需求与MQTT协议设计.md`
3. The relevant files under `docs/superpowers/`; do not read the directory blindly
4. `README.md`
5. The "Current Decisions Summary" section in `docs/DECISIONS.md`
6. `docs/TASK_BOARD.md`
7. `docs/FEATURES.md` and the relevant files under `docs/features/` and `docs/regression/`
8. 在新增菜单、新增页面和提交按钮时，需要验证权限和操作结果

Do not read all documents blindly.

Before coding:
1. Summarize the task.
2. Explain which documents were read.
3. Provide a short implementation plan.

After coding:
1. Update `docs/TASK_BOARD.md`.
2. Update `docs/DECISIONS.md` only if a new decision was made.
3. Add or update the matching record under `docs/changes/`; update current behavior under `docs/features/` when user-visible behavior changed.
4. Before switching between Mac and Windows, commit and push all intended changes; the other device must pull with `--ff-only` before coding.
