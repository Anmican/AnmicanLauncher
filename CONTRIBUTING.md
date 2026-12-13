# Contributing to Anmican Launcher

English | [简体中文](#贡献指南)

> If the two versions differ, the [Chinese version](#贡献指南) takes precedence.

## Commits and pull requests

Use the [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) format `type(scope): summary` for commit and PR titles. The scope is optional. Common types include `feat`, `fix`, `refactor`, `docs`, and `test`. When squashing a PR, preserve the title format and any breaking change marker.

## Breaking changes

Mark a change as breaking if it prevents existing data, settings, or features from working as before and users must migrate, reimport, or reconfigure something to restore normal use.

Place `!` immediately before the colon in both the commit and PR titles, as in `feat(drivers)!: change the driver configuration format`. Add a `BREAKING CHANGE:` footer to the commit message. In the PR description, explain which versions or users are affected, what happens to existing data, and what users need to do after upgrading. Use this marker even during testing.

## Releases

Before publishing a release, review the PRs merged for that release. For each PR marked with `!`, document the impact on users and the upgrade steps in the **Breaking changes** (破坏性变更) section of the release draft.

---

# 贡献指南

[English](#contributing-to-anmican-launcher) | 简体中文

## 提交与 PR

提交和 PR 标题使用 [Conventional Commits](https://www.conventionalcommits.org/zh-hans/v1.0.0/) 格式 `type(scope): summary`。范围可省略，常用类型有 `feat`、`fix`、`refactor`、`docs` 和 `test`。Squash 合并时，保留 PR 标题的格式和破坏性变更标记。

## 破坏性变更

如果改动导致已有数据、配置或功能无法继续正常使用，且需要用户额外迁移、重新导入或重新配置，应标记为破坏性变更。

在提交和 PR 标题的冒号前加 `!`，例如 `feat(drivers)!: 更改驱动配置格式`。在提交信息末尾加 `BREAKING CHANGE:`，并在 PR 描述中说明哪些版本或用户受影响、已有数据会怎样，以及升级后需要做什么。测试阶段也使用这个标记。

## 发布

发布前核对本次合入的 PR。发现标题带 `!` 时，把具体的用户影响和升级步骤写进 Release 草稿的「破坏性变更」一节。
