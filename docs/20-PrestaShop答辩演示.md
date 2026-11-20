# PrestaShop 答辩演示

## 启动

1. 打开 Docker Desktop。在仓库根目录执行 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/start-prestashop.ps1`。首次运行会下载官方 PrestaShop 9.2.1 镜像、启动独立 MySQL 8.0、安装演示商品，并关闭本地商城的外发邮件。两个容器使用独立数据卷，开启 Docker 后可自动恢复。
2. 从 `start.cmd` 启动 WebTest。更新自旧代码且后端仍在运行时，重启后端以加载新许可地址。
3. 打开 [商城](http://127.0.0.1:8088) 和 [工作台](http://127.0.0.1:5173)。在自己的工作空间中新建项目，名称可用「PrestaShop 本地商城」，地址使用 `http://127.0.0.1:8088`。使用此地址可与商城生成的链接匹配。

商城通过官方镜像运行，容器配置见 [Compose 文件](../scripts/prestashop.compose.yml)。商城数据库仅供容器网络访问。实际使用的初始凭据在本地首次启动时生成。

## 演示流程

在「页面结构」扫描以下路径。页面扫描用于取元素和定位方式，运行参数在启动用例时填写。

| 页面 | 扫描路径 | 展示内容 |
| --- | --- | --- |
| 注册页 | `/registration` | 姓名、邮箱、密码、两项必需同意框及创建账号按钮 |
| 登录页 | `/login` | 邮箱、密码、登录按钮 |
| 商品页 | `/1-1-hummingbird-printed-t-shirt.html` | 商品规格、数量和加购按钮 |

建议准备三条用例，逐条选择「可见运行」，每条结束后在「执行记录」打开报告。

1. **注册。** 姓名使用 `WebTest Demo`，邮箱和密码使用 `RUN_INPUT_EMAIL` 和 `RUN_INPUT_PASSWORD`。选中必需的隐私同意和条款确认框，点击 `Create account`，再访问 `/my-account` 并断言 `Welcome WebTest Demo`。每次重演使用一个新的 `example.test` 邮箱。
2. **重新登录。** 新的执行任务会启动独立浏览器会话。在 `/login` 复用刚才的邮箱和密码，点击 `Sign in`，访问 `/my-account` 并断言同一句欢迎语。若要展示显式退出，可在商城账户页点退出，再用同一账号登录。
3. **加购。** 用默认规格和数量，点击 `Add to cart`，在确认弹窗中断言 `Added to your cart` 和 `There is 1 item in your cart.`。现场可直接展示商品名和数量。商城显示购物车时使用 `/cart?action=show`，裸 `/cart` 会重定向。本次 WebTest 加购用例以弹窗作为断言页面。

答辩可以先展示扫描出的实际输入框和定位信息，再用「测试助手」基于商品页生成加购草稿，审核后运行。提前保存验证通过的手工用例，可在答辩现场直接使用。

## 验证记录

2026-11-20 在本机验证了商城启动和重复启动。WebTest 扫描注册、登录和样例商品页分别识别到 49、41 和 53 个交互元素，三页均无拦截请求。隔离工作空间的注册、重新登录、加购用例分别通过 10、6 和 3 步，并由系统生成报告。另用同一个 Chromium 会话实测了注册、显式退出、重新登录及加购弹窗。此轮使用手工编写的 WebTest 步骤，真实模型生成和答辩工作空间的案例准备需独立复核。

上游源码与安装入口见 [PrestaShop 9.2.1](https://github.com/PrestaShop/PrestaShop/releases/tag/9.2.1) 和 [Docker 安装文档](https://devdocs.prestashop-project.org/9/basics/installation/environments/docker/)。
