# 贡献指南

## 提交与 PR

提交和 PR 标题使用 [Conventional Commits](https://www.conventionalcommits.org/zh-hans/v1.0.0/) 格式 `type(scope): summary`。范围可省略，常用类型有 `feat`、`fix`、`refactor`、`docs` 和 `test`。Squash 合并时，保留 PR 标题的格式和破坏性变更标记。

会改变现有用户升级行为的改动，要在提交和 PR 标题的冒号前加 `!`。在提交信息末尾加 `BREAKING CHANGE:`，并在 PR 描述中说明哪些版本或用户受影响、已有数据会怎样，以及升级后需要做什么。测试阶段也使用这个标记。

## 发布

发布前核对本次合入的 PR。发现标题带 `!` 时，把具体的用户影响和升级步骤写进 Release 草稿的「破坏性变更」一节。
