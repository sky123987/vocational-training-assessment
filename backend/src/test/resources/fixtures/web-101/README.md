# WEB-101 Fixture

用于 SkillProof 真实 Runner 的零外部依赖示例项目（响应式商品列表）。

- 包含：搜索、分类筛选、加入购物车、空态。
- 构建：`npm install --no-audit --no-fund`（无第三方依赖，可离线）→ `npm run build`（仅用 Node 标准库复制到 `dist/`）
- 运行：`node server.mjs <port>`（Node 标准库静态服务器）
- Runner 通过 `fixture://web-101` 复制本目录，执行构建/启动，并用真实浏览器截图三视口。