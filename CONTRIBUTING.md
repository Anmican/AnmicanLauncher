# Contributing to Anmican Launcher

English | [简体中文](#贡献指南)

> If the two versions differ, the [Chinese version](#贡献指南) takes precedence.

## Commits and pull requests

Use the [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) format `type(scope): summary` for commit and PR titles. The scope is optional. Common types include `feat`, `fix`, `refactor`, `docs`, and `test`. When squashing a PR, preserve the title format and any breaking change marker.

## Testing responsibilities

- **Contributors** describe the expected behavior in the PR. When a change needs a new automated check, include the test in the PR and make sure CI runs it. For a bug fix, cover the original failure with a regression test where practical.
- **CI** runs the [unit tests and Debug distribution build](.github/workflows/ci.yml) for PRs targeting `main`. Use the results in the PR’s **Checks** tab for these checks. Running them locally is optional. You do not need to paste the same results into the PR.
- **Contributors** report checks that CI cannot perform, such as launching the game on a device or testing touch controls. Include the environment, steps, expected behavior and actual result. If you could not run a check, say what remains untested and what is needed to verify it.
- **Maintainers** review the CI results and any gaps before merging. If further manual testing is necessary, agree on who will run it and record the outcome in the PR.

## Breaking changes

Mark a change as breaking if it prevents existing data, settings, or features from working as before and users must migrate, reimport, or reconfigure something to restore normal use.

Place `!` immediately before the colon in both the commit and PR titles, as in `feat(drivers)!: change the driver configuration format`. Add a `BREAKING CHANGE:` footer to the commit message. In the PR description, explain which versions or users are affected, what happens to existing data, and what users need to do after upgrading. Use this marker even during testing.

## Releases

Tags with a suffix (e.g. `v0.2-rc.1`) publish a prerelease automatically. Stable tags create a draft for review. The workflow adds a **Breaking changes** section above the existing notes using the `BREAKING CHANGE:` footers of commits marked with `!`. Keep the footer in the final squash commit and describe the user impact and upgrade steps. A missing or empty footer stops the release.

Prereleases compare against the previous version tag. Stable releases compare against the previous stable tag so users who skipped prereleases still see the warnings.

---

# 贡献指南

[English](#contributing-to-anmican-launcher) | 简体中文

## 提交与 PR

提交和 PR 标题使用 [Conventional Commits](https://www.conventionalcommits.org/zh-hans/v1.0.0/) 格式 `type(scope): summary`。范围可省略，常用类型有 `feat`、`fix`、`refactor`、`docs` 和 `test`。Squash 合并时，保留 PR 标题的格式和破坏性变更标记。

## 测试分工

- **贡献者**在 PR 中说明改动后的预期行为。需要新增自动化检查时，随 PR 提交测试，并确保 CI 会运行。修复缺陷时，尽量补充能复现原问题的回归测试。
- **CI** 对目标分支为 `main` 的 PR 运行[单元测试和 Debug 分发构建](.github/workflows/ci.yml)。这些检查以 PR 的 **Checks** 页面显示的结果为准。贡献者可以在本地提前运行，无需在 PR 中重复粘贴相同的结果。
- **贡献者**负责说明 CI 无法覆盖的验证情况，例如真机启动游戏、测试触控操作。请在 PR 中写明测试环境、操作步骤、预期行为和实际结果。未能验证的项目，请注明还需测试什么、需要哪些条件。
- **维护者**在合并前核对 CI 结果和未验证项。需要补充手动测试时，与贡献者确认由谁执行，并将结果记录在 PR 中。

## 破坏性变更

如果改动导致已有数据、配置或功能无法继续正常使用，且需要用户额外迁移、重新导入或重新配置，应标记为破坏性变更。

在提交和 PR 标题的冒号前加 `!`，例如 `feat(drivers)!: 更改驱动配置格式`。在提交信息末尾加 `BREAKING CHANGE:`，并在 PR 描述中说明哪些版本或用户受影响、已有数据会怎样，以及升级后需要做什么。测试阶段也使用这个标记。

## 发布

带后缀的标签（如 `v0.2-rc.1`）自动发布预发布版，正式版生成草稿供审核。工作流从标题带 `!` 标记的提交中提取 `BREAKING CHANGE:`，在原有正文前加入「破坏性变更」。Squash 合并时请保留这段说明，写清用户影响和升级步骤。缺少说明或说明为空时会停止发布。

预发布版从上一个版本标签开始检查，正式版从上一个正式版标签开始检查，确保跳过预发布版的用户也能看到提醒。
