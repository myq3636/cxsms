/*
 * 新版路由页面共用（docs/Portal新版路由页面设计.md）：接口、客户 / 通道 / 国家 / 单价、预览并发布、从网关导入、发布记录、通道反查。
 * routing-v2.js（规则页面）和 number-routing-v2.js（号码路由页面）都用它。
 */
var RV2 = (function () {
    var base = { customers: [], dc: [], countries: [], prices: [], byCode: {}, dcByName: {}, priceIdx: {}, priceSnIdx: {} };

    function api(method, path, data, ok, fail) {
        var opt = {
            type: method,
            url: globalHost + '/api/v1/admin/routing2' + path,
            dataType: 'json',
            headers: { 'Content-Type': 'application/json;charset=utf-8', 'Authorization': localStorage.getItem('token') },
            success: function (res) {
                if (res.code === 200) {
                    ok(res.data, res);
                } else if (fail) {
                    fail(res.message);
                } else {
                    layer.alert(res.message || '操作失败', { icon: 2 });
                }
            },
            error: function () {
                if (fail) fail('请求失败'); else layer.alert('请求失败', { icon: 2 });
            }
        };
        // 当前网关（docs/Portal路由页面多网关设计.md 2.6）：每个请求都带上，调用的地方不用管
        if (RV2.gw && (!data || data.gw === undefined)) {
            var withGw = { gw: RV2.gw };
            for (var k in data) if (data.hasOwnProperty(k)) withGw[k] = data[k];
            data = withGw;
        }
        if (method === 'GET') {
            opt.data = data;
        } else {
            opt.data = JSON.stringify(data || {});
        }
        $.ajax(opt);
    }

    function get(url, ok) {
        $.ajax({
            type: 'GET', url: globalHost + url, dataType: 'json',
            headers: { 'Content-Type': 'application/json;charset=utf-8', 'Authorization': localStorage.getItem('token') },
            success: function (res) { if (res.code === 200) ok(res.data); },
            error: function () { layer.alert('读取失败：' + url, { icon: 2 }); }
        });
    }

    /** 客户、通道、国家、单价（和旧页面同样的接口） */
    function loadBase(done) {
        var n = 3;
        function one() { if (--n === 0) done(base); }
        get('/api/v1/admin/customer/list', function (d) {
            base.customers = d.customer || [];
            base.dc = d.dc || [];
            for (var i = 0; i < base.dc.length; i++) base.dcByName[base.dc[i].customerName] = base.dc[i];
            one();
        });
        get('/api/v1/admin/country/list', function (d) {
            base.countries = d.country || [];
            for (var i = 0; i < base.countries.length; i++) {
                var c = base.countries[i];
                if (!base.byCode[c.countryCode]) base.byCode[c.countryCode] = c;
            }
            one();
        });
        get('/api/v1/admin/unit/showprice?ssid=0', function (d) {
            base.prices = d || [];
            // 按 通道/客户 + 国家 建索引，不再每个单价格子扫一遍整张表（docs/Portal新版路由页面优化.md 10）；同一键取第一条，和原来的查找一样
            for (var i = 0; i < base.prices.length; i++) {
                var p = base.prices[i], k1 = p.ssid + '|' + p.countryCode, k2 = p.ssid + '|' + p.sn;
                if (!(k1 in base.priceIdx)) base.priceIdx[k1] = p.unitPrice;
                if (!(k2 in base.priceSnIdx)) base.priceSnIdx[k2] = p.unitPrice;
            }
            one();
        });
    }

    function price(ssid, cc) {
        var v = base.priceIdx[ssid + '|' + cc];
        return v === undefined ? '' : v;
    }
    /** 按国家简称（US、CA） */
    function priceBySn(ssid, sn) {
        var v = base.priceSnIdx[ssid + '|' + sn];
        return v === undefined ? '-' : v;
    }

    function countryName(cc) {
        var c = base.byCode[cc];
        return c ? c.name : cc;
    }

    function esc(s) {
        if (s === null || s === undefined) return '';
        return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
    }

    function statusColor(t) {
        if (!t) return '';
        if (t.indexOf('生效') === 0 && t.indexOf('未') < 0 && t.indexOf('部分') < 0) return 'color:#009688';
        if (t.indexOf('待') >= 0) return 'color:#FFB800';
        return 'color:#FF5722';
    }

    /** 各 Core 的加载结果一行 */
    function coreLine(cores) {
        if (!cores || !cores.length) return '没有 Core 的加载记录';
        var s = [];
        for (var i = 0; i < cores.length; i++) {
            var c = cores[i];
            var ok = c.result === 'ok';
            s.push('<span style="' + (ok ? 'color:#009688' : 'color:#FF5722') + '">' + esc(c.module) + ' ' + esc(c.result || '-') +
                (c.failed ? '（失败：' + esc(c.failed) + '）' : '') + '</span> ' + esc(c.loadedAt || ''));
        }
        return s.join(' · ');
    }

    // ---- 预览并发布（5.3、6.3）----

    function lines(arr, color) {
        var s = '';
        for (var i = 0; i < arr.length; i++) s += '<div style="color:' + color + ';white-space:pre-wrap;word-break:break-all">' + (color === '#FF5722' ? '- ' : '+ ') + esc(arr[i]) + '</div>';
        return s;
    }

    function publishFlow(file, after) {
        var load = layer.load(1);
        api('GET', '/preview', { file: file }, function (p) {
            layer.close(load);
            var h = '<div style="padding:15px;font-size:13px">';
            h += '<p>变更：新增 ' + p.added + ' · 修改 ' + p.modified + ' · 删除 ' + p.deleted + '</p>';
            if (p.problems && p.problems.length) {
                h += '<p style="color:#FF5722;margin-top:8px">不能发布，先改正：</p>';
                for (var i = 0; i < p.problems.length; i++) h += '<div style="color:#FF5722">· ' + esc(p.problems[i]) + '</div>';
                layer.open({ type: 1, title: '发布 ' + file, area: ['800px', '500px'], content: h + '</div>' });
                return;
            }
            for (var j = 0; j < (p.costAlerts || []).length; j++) h += '<p style="color:#FF5722">⚠ 成本高于报价：' + esc(p.costAlerts[j]) + '</p>';
            if (p.manualChange) h += '<p style="color:#FF5722">⚠ 网关上的文件在上次发布后被手工改过。建议先“从网关导入”；仍要发布需确认覆盖。</p>';
            if (p.firstPublish) h += '<p style="color:#FF5722">⚠ 网关上已有这个文件、这里还没发布过。建议先“从网关导入”；发布会覆盖（原文件先备份为 .bak.时间）。</p>';
            if (p.opFile) h += '<p style="color:#FFB800">旧的 _OP_routingInfo.cfg 会改名为 .bak（它的规则要先导入到这里和号码路由页面）。</p>';
            if (p.mainHasNumbers) h += '<p style="color:#FFB800">客户文件里的 A2PNumberRouting 会去掉（号码路由以号码文件为准）。</p>';
            h += '<p style="margin-top:8px">差异（左边红色：网关在用、将去掉；绿色：将新增）：</p>';
            h += '<div style="border:1px solid #e6e6e6;padding:8px;max-height:260px;overflow:auto;font-family:monospace">' +
                (p.removedLines.length || p.addedLines.length ? lines(p.removedLines, '#FF5722') + lines(p.addedLines, '#009688') : '没有差异') + '</div>';
            if (p.manualChange || p.firstPublish) {
                h += '<p style="margin-top:8px"><label><input type="checkbox" id="rv2Force"> 确认覆盖网关上的文件</label></p>';
            }
            h += '</div>';
            layer.open({
                type: 1, title: '发布 ' + file, area: ['900px', '600px'], content: h, btn: ['确认发布', '取消'],
                yes: function (idx) {
                    var force = $('#rv2Force').is(':checked');
                    if ((p.manualChange || p.firstPublish) && !force) {
                        layer.msg('请先勾选“确认覆盖网关上的文件”，或先从网关导入');
                        return;
                    }
                    layer.close(idx);
                    doPublish(file, p.baseMd5, force, after);
                }
            });
        });
    }

    function doPublish(file, baseMd5, force, after) {
        var load = layer.load(1);
        api('POST', '/publish', { file: file, baseMd5: baseMd5, force: force }, function (r) {
            layer.close(load);
            if (r.error) {
                layer.alert(esc(r.error), { icon: 2 });
                return;
            }
            // 最多等 90 秒（各 Core 最多 40 秒，再加 reload 和恢复的时间）；连续 5 次读不到状态也停（docs/Portal新版路由页面优化.md 2）
            var started = new Date().getTime(), misses = 0, poll = null, finished = false;   // finished: a request still out does not show a 2nd box
            function stop(title, text) {
                if (finished) return;
                finished = true;
                clearInterval(poll);
                layer.close(box);
                layer.open({ type: 1, title: title, area: ['640px', '380px'],
                    content: '<div style="padding:15px;white-space:pre-wrap;color:#FF5722">' + esc(text) + '</div>', end: after });
            }
            var box = layer.open({ type: 1, title: '发布进度', area: ['600px', '360px'],
                cancel: function () { finished = true; clearInterval(poll); after(); },
                content: '<div id="rv2Progress" style="padding:15px;white-space:pre-wrap">已上传，已发送 RELOAD_ROUTING，等各 Core 加载（最多 40 秒）……</div>' });
            poll = setInterval(function () {
                api('GET', '/publish/status', { id: r.id }, function (s) {
                    misses = 0;
                    if (!s.result || s.result === 'running') {
                        if (new Date().getTime() - started > 90000) {
                            stop('发布结果未知', '90 秒还没有结果：Portal 可能还在等各 Core 加载，也可能中途重启过。\n稍后在“发布记录”里查看这次发布（#' + r.id + '）的结果，' +
                                '或看规则页面上各 Core 的加载状态。');
                        }
                        return;
                    }
                    if (!finished) {
                        finished = true;
                        clearInterval(poll);
                        var text = { ok: '发布成功，各 Core 已加载', failed: '加载失败，各 Core 仍用原来的规则。网关上的文件是否已恢复为发布前的内容见下面；改正后再发布', interrupted: 'Portal 中途重启，没有确认结果：看各 Core 的加载状态，有问题改正后重新发布', timeout: '超时：有 Core 还没加载', unknown: '已上传并 reload，但没有 Core 的加载记录，未确认' }[s.result] || s.result;
                        $('#rv2Progress').text(text + '\n\n' + (s.detail || ''));
                        layer.close(box);
                        layer.open({ type: 1, title: '发布结果', area: ['640px', '380px'],
                            content: '<div style="padding:15px;white-space:pre-wrap;' + (s.result === 'ok' ? 'color:#009688' : 'color:#FF5722') + '">' + esc(text) + '</div><div style="padding:0 15px;white-space:pre-wrap">' + esc(s.detail || '') + '</div>',
                            end: after });
                    }
                }, function () {
                    if (++misses >= 5) stop('发布结果未知', '连续 5 次读不到发布状态（网络或 Portal 重启）。稍后在“发布记录”里查看这次发布（#' + r.id + '）的结果。');
                });
            }, 2000);
        });
    }

    // ---- 从网关导入（第 8 节）----

    function importFlow(file, after) {
        var load = layer.load(1);
        api('POST', '/import', { file: file, confirm: false }, function (p) {
            layer.close(load);
            var h = '<div style="padding:15px;font-size:13px"><p>网关在用的内容转成 ' + p.rules.length + ' 条规则，导入后<b>替换这里这个文件的全部规则</b>（都是待发布）。</p>';
            for (var i = 0; i < p.notes.length; i++) h += '<div>· ' + esc(p.notes[i]) + '</div>';
            if (p.problems.length) {
                h += '<p style="color:#FF5722;margin-top:8px">导入后要先改正这些才能发布：</p>';
                for (var j = 0; j < p.problems.length; j++) h += '<div style="color:#FF5722">· ' + esc(p.problems[j]) + '</div>';
            }
            if (p.rules.length > 300) h += '<p style="color:#FFB800;margin-top:8px">下面只列出前 300 条，共 ' + p.rules.length + ' 条，确认导入的是全部（docs/Portal新版路由页面优化.md 7）。</p>';
            h += '<table class="layui-table" style="margin-top:8px"><tr><th>配置</th><th>分组 / 号码</th><th>优先级</th><th>通道</th><th>条件</th></tr>';
            for (var k = 0; k < Math.min(p.rules.length, 300); k++) {
                var r = p.rules[k];
                h += '<tr><td>' + esc(r.layer + ' ' + r.level) + '</td><td>' + esc(r.layer === 'number' ? (r.numberCount + ' 个号码') : r.groupKeys) + '</td><td>' + esc(r.priority) +
                    '</td><td>' + esc(r.relay) + '</td><td>' + esc([r.sender, r.keywordId, r.excludeSender].join(' ')) + '</td></tr>';
            }
            h += '</table></div>';
            layer.open({
                type: 1, title: '从网关导入 ' + file, area: ['900px', '600px'], content: h, btn: ['确认导入', '取消'],
                yes: function (idx) {
                    api('POST', '/import', { file: file, confirm: true }, function (r) {
                        layer.close(idx);
                        if (r.error) layer.alert(esc(r.error), { icon: 2 });
                        else layer.msg('已导入 ' + r.imported + ' 条，检查后发布', { icon: 1 });
                        after();
                    });
                }
            });
        });
    }

    // ---- 发布记录（5.6）----

    function historyTab(file, $box, canEdit, after) {
        api('GET', '/history', { file: file }, function (rows) {
            var h = '<table class="layui-table"><tr><th>时间</th><th>人</th><th>结果</th><th>说明</th><th>操作</th></tr>';
            for (var i = 0; i < rows.length; i++) {
                var r = rows[i];
                h += '<tr><td>' + esc(r.publishedAt ? new Date(r.publishedAt).toLocaleString() : '') + '</td><td>' + esc(r.publishedBy) + '</td><td style="' +
                    (r.result === 'ok' ? 'color:#009688' : 'color:#FF5722') + '">' + esc(r.result) + '</td><td style="white-space:pre-wrap;text-align:left !important">' + esc(r.detail) +
                    '</td><td><a class="rv2Text" data-id="' + r.id + '">查看文件</a>' + (canEdit ? ' <a class="rv2Rollback" data-id="' + r.id + '">回滚到这一版</a>' : '') + '</td></tr>';
            }
            $box.html(h + '</table>' + (rows.length ? '' : '<p>还没有发布记录</p>'));
            $box.find('.rv2Text').on('click', function () {
                api('GET', '/history/text', { id: $(this).data('id') }, function (t) {
                    layer.open({ type: 1, title: '发布 #' + t.id, area: ['900px', '600px'],
                        content: '<pre style="padding:10px;white-space:pre-wrap;word-break:break-all">' + esc(t.text) + '</pre>' });
                });
            });
            $box.find('.rv2Rollback').on('click', function () {
                var id = $(this).data('id');
                layer.confirm('用这次发布的文件替换现在的全部规则（都标为待发布，再发布才生效）？', function (idx) {
                    api('POST', '/rollback', { id: id }, function () { layer.close(idx); layer.msg('已回滚为待发布', { icon: 1 }); after(); });
                });
            });
        });
    }

    // ---- 通道反查（5.5）----

    function channelTab($box) {
        var opts = '<option value=""></option>';
        for (var i = 0; i < base.dc.length; i++) opts += '<option value="' + esc(base.dc[i].customerName) + '">' + esc(base.dc[i].customerName) + ' (' + esc(base.dc[i].ssid) + ')</option>';
        $box.html('<form class="layui-form"><div class="layui-inline"><label class="layui-form-label">通道</label><div class="layui-input-inline"><select id="rv2Ch" lay-filter="rv2Ch" lay-search="">' +
            opts + '</select></div></div></form><div id="rv2ChOut" style="margin-top:10px"></div>');
        layui.form.render();
        layui.form.on('select(rv2Ch)', function (d) {
            if (!d.value) return;
            api('GET', '/channel', { name: d.value }, function (r) {
                var all = (r.routing || []).concat(r.routingNumber || []);
                var h = '<p>' + all.length + ' 个文件使用通道 ' + esc(d.value) + '</p><table class="layui-table"><tr><th>文件</th><th>ssid</th><th>规则数</th><th></th></tr>';
                for (var i = 0; i < all.length; i++) {
                    h += '<tr><td>' + esc(all[i].customer) + '</td><td>' + esc(all[i].ssid) + '</td><td>' + esc(all[i].routes) + '</td><td><a class="rv2ChRoutes" data-c="' + esc(all[i].customer) + '">明细</a></td></tr>';
                }
                $('#rv2ChOut').html(h + '</table>');
                $('#rv2ChOut .rv2ChRoutes').on('click', function () {
                    var c = $(this).data('c');
                    api('GET', '/channel/routes', { name: d.value, customer: c }, function (routes) {
                        layer.open({ type: 1, title: c + ' 使用 ' + d.value, area: ['900px', '500px'], content: routesTable(routes) });
                    });
                });
            });
        });
    }

            /**
     * 通道反查的明细（网关的 channelRoutes：每条规则一个对象，type 是配置名，其余是规则的属性）画成表格，原来是 JSON 原文（docs/Portal新版路由页面优化.md 6）
     */
    function routesTable(routes) {
        if (!routes || !routes.length) return '<p style="padding:15px">网关上没有这个通道的规则（可能刚发布还没加载）</p>';
        var MAIN = ['type', 'PhonePrefix', 'Opid', 'Number', 'Priority', 'Relay'];
        var h = '<div style="padding:10px"><p>' + routes.length + ' 条规则</p><table class="layui-table"><tr><th>配置</th><th>号段 / 运营商</th><th>优先级</th><th>通道</th><th>其他条件</th></tr>';
        for (var i = 0; i < routes.length; i++) {
            var r = routes[i], group = r.PhonePrefix || r.Opid || '', rest = [];
            if (r.Number) group = (group ? group + '；' : '') + String(r.Number).split(/[;,]/).length + ' 个号码';
            for (var k in r) if (r.hasOwnProperty(k) && MAIN.indexOf(k) < 0) rest.push(k + '=' + r[k]);
            h += '<tr><td>' + esc(r.type) + '</td><td style="word-break:break-all">' + esc(group.length > 120 ? group.substring(0, 120) + '…' : group) + '</td><td>' +
                esc(r.Priority || '') + '</td><td style="word-break:break-all">' + esc(r.Relay || '') + '</td><td style="word-break:break-all">' + esc(rest.join('；')) + '</td></tr>';
        }
        return h + '</table></div>';
    }
        /**
     * “网关”下拉框（docs/Portal路由页面多网关设计.md 2.6）：有多套网关时显示，选中 /files 用的那套；换网关时 RV2.gw 跟着换，再调 changed。
     * 没有分到网关的客户写在 #unassigned。
     */
    function gatewayBox(f, changed) {
        RV2.gw = f.gateway || '';
        var list = f.gateways || [];
        if (list.length > 1) {
            var $s = $('#gateway').empty();
            for (var i = 0; i < list.length; i++) {
                $s.append('<option value="' + esc(list[i].key) + '"' + (list[i].key === RV2.gw ? ' selected' : '') + '>' + esc(list[i].name || list[i].key) +
                    (list[i].name && list[i].name !== list[i].key ? '（' + esc(list[i].key) + '）' : '') + '</option>');
            }
            $('#gwBox').show();
            layui.form.on('select(gateway)', function (d) { RV2.gw = d.value; changed(); });
        }
        var u = f.unassigned || [];
        $('#unassigned').text(u.length ? u.length + ' 个客户没有分到网关（customer_info.site 为空或不在 routing.v2.gateways 里），不能在这里编辑：' +
            u.slice(0, 20).join('、') + (u.length > 20 ? ' …' : '') : '');
    }
    /** 列表里这条规则的修改时间：删除、撤销时带上，别人改过就不执行（docs/Portal新版路由页面优化.md 3） */
    function updatedAtOf(rows, id) {
        for (var i = 0; i < rows.length; i++) if (String(rows[i].id) === String(id)) return rows[i].updatedAt;
        return undefined;
    }
    return { gw: decodeURIComponent((/[?&]gw=([^&]*)/.exec(location.search) || [])[1] || ''), gatewayBox: gatewayBox,
        base: base, api: api, updatedAtOf: updatedAtOf, loadBase: loadBase, price: price, priceBySn: priceBySn, countryName: countryName, esc: esc, statusColor: statusColor,
        coreLine: coreLine, publishFlow: publishFlow, importFlow: importFlow, historyTab: historyTab, channelTab: channelTab };
})();
