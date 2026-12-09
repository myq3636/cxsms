# Portal 路由页面多网关设计

> 日期：2026-12-10。新版路由页面（《Portal新版路由页面设计》）原来只认一套网关：一个 state Redis、一组写文件的机器。正式环境以后只部署一台 Portal，但可能管几套网关。本文是让路由页面支持多套网关的设计和实现。
> 代码里的注释引用本文，例如 `docs/Portal路由页面多网关设计.md`。

## 1. 前提（2026-12-10 确认）

| 问题 | 结论 |
| --- | --- |
| Portal 部署几台 | 一台 |
| 几套网关的路由是什么关系 | **各管各的客户**：每套网关有自己的客户和路由文件 |
| conf 目录 | **各自独立**：每套网关有自己写文件的机器 |
| 同一个客户会不会同时在两套网关上 | 不会 |
| 客户属于哪套网关 | `customer_info.site`（客户同步任务从计费系统取来，例如 `POP1`） |

## 2. 设计

### 2.1 网关 = `customer_info.site` 的一个值

配置 `routing.v2.gateways` 列出各套网关，键就是 `site` 的值；每套网关一组配置：

```properties
routing.v2.gateways=POP1,POP2
routing.v2.gateway.POP1.name=\u65b0\u52a0\u5761   # 新加坡：中文要写成 \uXXXX（Spring Boot 按 ISO-8859-1 读 .properties，直接写中文会乱码）
routing.v2.gateway.POP1.redis.host=10.0.1.5        # 这套网关的 state Redis
routing.v2.gateway.POP1.redis.port=6379
routing.v2.gateway.POP1.redis.password=<填写>
routing.v2.gateway.POP1.redis.database=0
routing.v2.gateway.POP1.upload.hosts=10.0.1.10      # 写路由文件的机器（和 upload.routing.hosts 同样的写法）
routing.v2.gateway.POP1.upload.passwords=<填写>
routing.v2.gateway.POP1.upload.dst-dir=/usr/local/a2p/conf/routing   # 不配时用 upload.routing.dst.dir
routing.v2.gateway.POP1.reload.hosts=               # routing.v2.reload=telnet 时用，不配时用 reload.routing.hosts
routing.v2.gateway.POP2.name=\u9999\u6e2f       # 香港
...
```

- `redis.host` 也可以不配，改为 `routing.v2.gateway.X.redis=primary`（或 `secondary`），共用 Portal 已有的 `spring.redis.primary.*` / `secondary.*` 连接。
- **不配 `routing.v2.gateways`**：只有一套网关，用原来的 `routing.v2.redis`、`upload.routing.*`、`reload.routing.hosts`，和现在完全一样。现网不改配置也能升级。
- 配了但某套网关缺 Redis 或写文件的机器：Portal 启动失败，日志写明缺哪一项，不会带着错的配置跑起来。

### 2.2 一套网关一个服务实例

`RoutingV2ServiceImpl` 原来的逻辑都是“对这一套网关”做的：读它的 Redis、写它的机器、看它的 Core。现在：

- 每套网关建一个 `RoutingV2ServiceImpl` 实例（**网关实例**），带着这套网关的 Redis、写文件的机器、reload 设置，以及 `site`。
- Spring 管的那个 bean 负责**分派**：接口带来网关，交给对应的网关实例去做。只有一套网关时，bean 自己就是网关实例。
- 原有的发布、确认、失败恢复、差异、导入、通道反查等逻辑不用改写，只是数据库查询加上网关条件。

网关实例里：

| 内容 | 按网关区分的方式 |
| --- | --- |
| 客户列表、找客户的 ssid | 只看 `site` 等于这套网关的客户（不区分大小写，去掉空白） |
| 通道（`customer_info` 里 role=vendor 的） | `site` 等于这套网关，或 `site` 为空的 |
| 默认路由文件 | 这套网关 Redis 里的 `routingkey`，加上数据库里这套网关的 |
| 规则、发布记录 | 数据库查询加 `gateway = 这套网关` |
| “正在发布”的锁 | 键是 `网关|文件` |
| 通道 ssid → 名称（`showRoutingCompare` 显示用） | 所有客户（ssid 不分网关） |

### 2.3 数据库

`routing_rule`、`routing_publish` 加一列 `gateway VARCHAR(32) NOT NULL DEFAULT ''`。各套网关的默认路由文件可能同名，所以一个文件要用“网关 + 文件名”区分。只有一套网关时这一列为空。

号码表 `routing_rule_number` 不变：号码文件都是客户的（`{客户}_num`），客户不会同时在两套网关上，文件名不会重复。

脚本 `db/2026-12-10-routing-v2-gateway.sql`：

1. 加列和索引（只有一套网关时也要执行：代码会写这一列）。
2. 以后从一套网关改成多套时，把原来的数据（`gateway` 为空）归到各自的网关：客户文件按 `customer_info.site`；默认路由文件要手工指定属于哪套网关。

Portal 启动时检查：没有 `gateway` 列，记 ERROR，提示先执行脚本；配了多套网关但还有 `gateway` 为空的规则，记 WARN。

### 2.4 没有分到网关的客户

`site` 为空，或者 `site` 不在 `routing.v2.gateways` 里的客户，**不放进任何一套网关**：页面上单独列出“N 个客户没有分到网关”，这些客户不能编辑和发布。这样不会把路由文件写到客户不在的网关上。

### 2.5 接口

| 接口 | 网关从哪里来 |
| --- | --- |
| `files`、`rules`、`preview`、`history`、`channel`、`channel/routes` | 参数 `gw`；`files` 不带 `gw` 时取第一套网关 |
| `publish`、`import`、新增规则（`rule/save` 的 id 为 0） | 请求体里的 `gw` |
| 修改、删除、撤销规则，号码的查看和上传 | 规则所在的网关（数据库里的 `gateway`） |
| `rollback` | 那次发布所在的网关 |
| `publish/status`、`history/text`、`number/export` | 只读数据库，不需要网关 |
| `/routing/showRoutingCompare`（外部系统在调） | 新增可选参数 `gateway`；不带时按 ssid 找客户所在的网关；只给了 `file`（默认路由文件）时，依次在各套网关里找 |

`files` 的返回增加：`gateways`（各套网关的键和名称）、`gateway`（这次用的网关）、`unassigned`（没有分到网关的客户）。

带了不存在的网关时返回错误“没有这个网关”。

### 2.6 页面

- 规则页面、号码路由页面的最前面加“网关”下拉框；只有一套网关时隐藏。
- 换网关后重新取这套网关的文件列表，清空当前文件。
- `RV2.api` 自动给每个请求带上当前网关（`RV2.gw`）；编辑窗口、号码路由页面的链接都带上 `gw` 参数。

### 2.7 不变的

- 只有一套网关时（不配 `routing.v2.gateways`），页面、接口、文件、reload 都和原来一样，只是数据库多了一列。
- 旧的路由页面（已经停用写操作）、模拟器计数等用 Portal 自己 Redis 的功能，不受影响。
- A 上的路由预览（19528）：它自己创建服务实例，没有多网关配置，按一套网关运行；但它的数据库 `routing_preview` 也要执行加列脚本，预览服务的源码要跟着新的接口改（`tools/preview/RoutingPreviewServer.java`）。

## 3. 实现

| 部分 | 文件 | 内容 |
| --- | --- | --- |
| 数据库 | `db/2026-12-10-routing-v2-gateway.sql` | 加列、索引；从一套网关改成多套时的归类语句（注释里） |
| | `db/2026-12-01-routing-v2.sql` | 新建的库直接带这一列 |
| 实体、Mapper | `RoutingRule`、`RoutingPublish` | 字段 `gateway` |
| | `RoutingRuleMapper.files(gateway)` | 待发布条数按网关统计 |
| 网关访问 | `GatewayRedis.using(primary/secondary)`、`GatewayRedis.connect(host, port, password, db)` | 多建一个网关的 Redis 访问 |
| | `GatewayFiles.of(hosts, passwords, dir)` | 多建一个网关的写文件 |
| 服务 | `RoutingV2ServiceImpl` | `initGateways`（启动时按配置建网关实例，检查列）、`forGateway`、分派 `on(gw)` / `onRule(id)` / `onSite(site)`；客户按 `site` 过滤（`allCustomers`），ssid → 名称用所有客户（`everyCustomer`）；查询加 `gateway`；发布锁按“网关|文件”；`files` 返回 `gateways`、`gateway`、`unassigned` |
| 接口 | `RoutingV2Controller` | GET 参数 `gw`，POST 请求体 `gw`；“没有这个网关”的错误原样返回页面（本控制器内的 `@ExceptionHandler`） |
| | `AdminController` `/routing/showRoutingCompare` | 可选参数 `gateway`；多套网关时返回结果多一项 `gateway` |
| 页面 | `routing-v2.html`、`number-routing-v2.html` | “网关”下拉框（`#gwBox`）、没有分到网关的客户（`#unassigned`） |
| | `routing-v2-common.js` | `RV2.gw`（编辑窗口从地址栏的 `gw` 取）、`RV2.api` 自动带 `gw`、`RV2.gatewayBox` |
| | `routing-v2.js`、`number-routing-v2.js` | 文件 / 客户下拉框可重建（`fillFiles`、`fillCustomers`），换网关时清空；编辑窗口、号码路由页面的链接带 `gw` |
| 预览服务 | `tools/preview/RoutingPreviewServer.java` | 跟着新的控制器参数改（按一套网关运行） |
| 配置 | 两个 `.example` | 注释掉的多网关配置样例 |
| | 网关仓库 `docs/配置项说明.md` 6.10 | `routing.v2.redis`、`routing.v2.reload`（原来漏了）和多网关的各项 |

## 4. 验证（测试机 A）

**分派和按网关区分**：服务实例用替身（客户表、规则表、发布表、各网关的 Redis），按下面的配置启动：

```properties
routing.v2.gateways=POP1, POP2
routing.v2.gateway.POP1.name=新加坡      routing.v2.gateway.POP1.redis=primary
routing.v2.gateway.POP1.upload.hosts=local
routing.v2.gateway.POP2.name=香港        routing.v2.gateway.POP2.redis.host=127.0.0.1（port 6390）
routing.v2.gateway.POP2.upload.hosts=10.0.0.2  routing.v2.gateway.POP2.reload.hosts=10.0.0.3
```

客户：CUSTA（POP1）、CUSTB（` pop2 `，小写带空格）、CUSTC（空）、CUSTD（POP9，没配）；通道：V1（POP1）、V2（空）、V3（POP2）。

| 检查 | 结果 |
| --- | --- |
| 不配 `routing.v2.gateways` | 一套网关（键为空），4 个客户都在，没有“未分到网关”，按 `gateway=''` 查 |
| 按配置建网关 | POP1（新加坡，共用 primary）、POP2（香港，自己的 Redis，reload 地址 10.0.0.3） |
| 某套网关缺 `upload.hosts` | 启动失败：“routing.v2.gateway.POP3.upload.hosts is not set” |
| 还有 `gateway` 为空的规则 | 启动时 WARN，指向脚本第 2 步 |
| `files(POP1)` / `files(POP2)` / `files('')` | CUSTA / CUSTB / 同 POP1；默认文件各自来自自己的 Redis（POP2 多一个 `OTP_default`）；待发布条数按各自网关查 |
| 没分到网关的客户 | CUSTC、CUSTD（POP9） |
| 不存在的网关 `POP7` | “没有这个网关：POP7” |
| 通道 | POP1：V1、V2；POP2：V2、V3 |
| 找客户 ssid | CUSTB 在 POP1 找不到（-1，不能发布），在 POP2 是 102 |
| 规则、上次发布、发布记录的查询 | 都带 `gateway = POP2 AND file_name = …` |
| 规则 7（在 POP2）的修改、删除 | 交给 POP2 |
| POP2 发布后 reload | 只发到 POP2 的 Redis（POP1 0 次，POP2 1 次） |
| `showRoutingCompare` 不带网关 | ssid 102 → POP2；ssid 101 → POP1；只给默认文件 → 第一套有它的网关 |

**数据库脚本**（A 上的临时库，测试后已删除）：按原来的建表语句建表、写入数据，执行加列，再执行第 2 步的归类：CUSTA → POP1，CUSTB 和 `CUSTB_num` → POP2（`site` 前后的空格去掉；同名的通道 CUSTB 没有被误认），CUSTC（`site` 为空）保持为空；默认文件按手工语句归到 POP1。新的建表语句单独执行：两张表都有 `gateway` 列和索引。

**页面**（本地 node，载入真实的 `routing-v2-common.js`）：编辑窗口从地址栏取到 `gw=POP2`，GET、POST 请求都自动带上；调用方自己给了 `gw` 时不覆盖；没有网关时不带。两套网关时显示下拉框（“新加坡（POP1）”“香港（POP2）”），列出没有分到网关的客户，换网关时通知页面一次；一套网关时不显示。3 个 JS 文件 `node --check` 通过。

**编译**：改动的 9 个 Java 文件编译出 32 个错误，都是原来就有的 Lombok（`log`、getter / setter）和 `sun.misc.BASE64`；预览服务的源码按新接口编译通过。

### 4.1 测试机上的端到端验证（2026-12-10）

新代码（本文的多网关，以及《Portal新版路由页面优化》第 1～3、5～10 项）部署到 A 的路由预览（19528）后，另起一个临时实例（19529，同样的代码、同一个库 `routing_preview`、同一套测试网关，用临时生成的登录密码），通过接口测试。测试网关当时加载着 12 个路由文件、两个 Core（CoreEngine1、CoreEngine4）。为了不影响正在用的客户，**只用测试客户 RTCUST 发布**（测试前它没有路由文件）。

| 检查 | 结果 |
| --- | --- |
| `files`：一套网关 | `gateways` 只有一项（键为空），没有“未分到网关”，RTCUST 在客户列表里 |
| 新增两条规则（主路由、备份 1，带备注） | 保存成功 |
| 只读用户 `rtview` 保存 | 拒绝：“只有管理员（role=1）可以修改和发布路由” |
| 带旧的修改时间保存、删除 | 拒绝：“这条规则在你打开之后被 rt 改过……这次操作没有执行” |
| 带读到的修改时间保存 | 成功；另一人仍拿着这个旧时间再保存，被拒绝 |
| 预览 | 没有问题，新增 2 条，不是第一次发布，没有手工修改 |
| 发布 | 两个 Core 都确认加载（`已加载 03:53:56`），结果 ok；规则状态都是“生效” |
| 发布记录、文件内容 | 有这次发布；文件以 `# generated by portal` 开头，有 CCBSSID 和备注 |
| 通道反查、明细 | 找到 RTCUST；明细的字段是 `type`、`PhonePrefix`、`Priority`、`Relay`（页面表格用的） |
| `showRoutingCompare`（RTCUST 的 ssid） | 2 条规则；一套网关时没有 `gateway` 字段 |
| 改一条规则后发布，**发出后立刻杀掉实例**，再启动 | 启动日志 WARN “1 publish(es) cut by a restart marked interrupted”；这次发布的结果是 `interrupted`，说明里写明 Portal 重启、没有确认 |
| 之后的规则状态、预览 | 改过的那条仍是“修改待发布”（没有确认，不算发布了）；预览没有误报“手工修改” |
| 再发布一次 | ok，规则都“生效” |

测试后恢复原状：RTCUST 的路由文件移出网关目录（放在预览的 `backup-20261210b/`），发 `RELOAD_ROUTING`，两个 Core 加载成功、不再有 RTCUST，仍是 12 个路由文件；`routing_preview` 里测试写入的规则和发布记录删除（测试前两张表都是空的）；临时实例停掉，临时目录删除。

**没在服务器上测的**：
- 发布后加载失败时自动恢复：要让测试网关真的加载失败，会影响测试网关，只做了隔离测试（《Portal新版路由页面优化》第 4 节）。
- 多套网关：只有一套测试网关，预览也按一套网关运行；多网关的分派只做了隔离测试（上面）。
- 页面在浏览器里的效果。

## 5. 部署

1. **先执行** `db/2026-12-10-routing-v2-gateway.sql` 的第 1 步（加列）。只有一套网关也要执行，否则路由页面的查询会出错，启动日志里有 ERROR 提示。
2. 只有一套网关：不用改配置。
3. 有多套网关：
   - 在 `application-prod.properties` 里配 `routing.v2.gateways` 和每套网关的各项（见 2.1、`.example` 里的样例）。
   - 确认 `customer_info.site` 的值和 `routing.v2.gateways` 一致；页面上“没有分到网关”的客户要先在计费系统里补上 `site`。
   - 原来已经有数据的，执行脚本第 2 步，把规则和发布记录归到各自的网关。
4. A 上的路由预览要更新时：`routing_preview` 库也执行第 1 步；预览服务的 `mappers/RoutingRuleMapper.xml` 换成新的；源码用 `tools/preview/RoutingPreviewServer.java`。
