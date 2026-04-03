# MatrixStorage

`MatrixStorage` 是 Matrix 系列的仓储插件，提供：

- 玩家邮箱
- 个人仓库
- 仓库/邮箱格子解锁
- 位置型实体仓库
- MatrixShop 外部仓库投递对接
- CraftEngine / ItemsAdder / Nexo 自定义方块与家具接入

技术栈：

- TabooLib 6
- Kotlin
- MatrixLib 作为前置插件

当前代码库默认支持 `sqlite / mysql / redis / yaml` 四种后端，并接入统一的 Matrix 文档站。

当前新增重点：

- 共享货币定义来自 `MatrixLib`
- `MatrixLib / MatrixShop / MatrixStorage` 三端同步 `Economy/currency.yml`
- 仓库与邮箱支持多条件、多价格、多货币解锁格子
- 玩家总览页可直接执行容量扩容
