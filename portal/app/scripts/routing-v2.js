/*
 * 路由管理（新版，docs/Portal新版路由页面设计.md 5.1～5.6）：客户文件和默认路由文件的二次、运营商、普通路由。
 * 号码路由在 number-routing-v2.html。排序 = 网关的匹配顺序：层 → 级 → 分组（具体到宽泛）→ 优先级。
 */
layui.use(['layer', 'form', 'laypage', 'element'], function () {
    var form = layui.form, laypage = layui.laypage, element = layui.element;
    var LAYER_NAME = { sec: '二次', op: '运营商', main: '普通' };
    var PAGE = 50;
    var current = null, rows = [], canEdit = false, folded = {};
    var shown = [];   // 分页用：rows 的下标；折叠的一层只留第一条（只画标题行），docs/Portal新版路由页面优化.md 8

    function levelName(l) { return l === 0 ? '主路由' : '备份' + l; }
    for (var l = 0; l <= 10; l++) $('#level').append('<option value="' + l + '">' + levelName(l) + '</option>');

    RV2.loadBase(function (b) {
        $('#country').append('<option value=""></option>');
        var seen = {};
        for (var i = 0; i < b.countries.length; i++) {
            var c = b.countries[i];
            if (seen[c.sn]) continue;
            seen[c.sn] = 1;
            $('#country').append('<option value="' + c.sn + '">' + RV2.esc(c.name) + '</option>');
        }
        $('#channel').append('<option value=""></option>');
        for (var j = 0; j < b.dc.length; j++) $('#channel').append('<option value="' + RV2.esc(b.dc[j].customerName) + '">' + RV2.esc(b.dc[j].customerName) + ' (' + b.dc[j].ssid + ')</option>');
        RV2.api('GET', '/files', {}, function (f) {
            canEdit = f.canEdit;
            if (!canEdit) $('.rv2-edit-only').hide();
            // 换网关：清空当前文件，取那套网关的文件（docs/Portal路由页面多网关设计.md 2.6）
            RV2.gatewayBox(f, function () {
                current = null;
                rows = [];
                $('#rows').html('');
                $('#bar').html('');
                $('#pager').html('');
                RV2.api('GET', '/files', {}, fillFiles);
            });
            fillFiles(f);
            RV2.channelTab($('#channelTab'));
        });
    });

    form.on('select(file)', function (d) { current = d.value || null; load(); });

    function fillFiles(f) {
        $('#file').empty().append('<option value=""></option>');
        for (var k = 0; k < f.customers.length; k++) {
            $('#file').append('<option value="' + RV2.esc(f.customers[k].file) + '">' + RV2.esc(fileText(f.customers[k], false)) + '</option>');
        }
        for (var m = 0; m < f.defaults.length; m++) {
            $('#file').append('<option value="' + RV2.esc(f.defaults[m].file) + '">' + RV2.esc(fileText(f.defaults[m], true)) + '</option>');
        }
        form.render();
    }

    function fileText(c, isDefault) {
        return (isDefault ? '默认路由：' + c.file.replace(/_default$/, '') : c.file + ' (' + c.ssid + ')') + (c.pending > 0 ? ' · ' + c.pending + ' 条待发布' : '');
    }

    /** 下拉框里的“N 条待发布”：保存、删除、撤销、导入、发布、回滚之后重新取（原来只在打开页面时取），docs/Portal新版路由页面优化.md 9 */
    function refreshFiles() {
        RV2.api('GET', '/files', {}, function (f) {
            var t = {};
            for (var k = 0; k < f.customers.length; k++) t[f.customers[k].file] = fileText(f.customers[k], false);
            for (var m = 0; m < f.defaults.length; m++) t[f.defaults[m].file] = fileText(f.defaults[m], true);
            $('#file option').each(function () {
                var v = $(this).val();
                if (v && t[v] !== undefined) $(this).text(t[v]);
            });
            form.render('select');
        }, function () { });
    }

    function changed() {
        load();
        refreshFiles();
    }
    form.on('submit(search)', function () { load(); return false; });
    element.on('tab(rv2Tabs)', function (d) {
        if (d.index === 2 && current) RV2.historyTab(current, $('#historyTab'), canEdit, changed);
    });

    function load() {
        if (!current) return;
        var q = { file: current, country: $('#country').val(), layer: $('#layer').val(), level: $('#level').val(), channel: $('#channel').val(), sender: $('#sender').val() };
        RV2.api('GET', '/rules', q, function (r) {
            canEdit = r.canEdit;
            rows = r.rules;
            var bar = '共 ' + rows.length + ' 条 · ' + (r.firstPublish ? '这里还没发布过' : '') + ' ' + RV2.coreLine(r.cores);
            if (r.defaultFile) bar += ' · 业务类型 ' + RV2.esc(r.serviceType) + '，默认文件 ' + RV2.esc(r.defaultFile);
            if (r.numberRules > 0) bar += ' · 号码路由 ' + r.numberRules + ' 条规则、' + r.numberTotal + ' 个号码 <a href="./number-routing-v2.html?gw=' + encodeURIComponent(RV2.gw) + '&customer=' + encodeURIComponent(current) + '">[去号码路由]</a>';
            if (r.warnings) bar += '<div style="color:#FF5722">网关加载时忽略的配置：' + RV2.esc(r.warnings) + '</div>';
            $('#bar').html(bar);
            layout(null);
            if ($('.layui-tab-title .layui-this').index() === 2) RV2.historyTab(current, $('#historyTab'), canEdit, changed);
        });
    }

    function groupsText(g) {
        if (!g) return 'all';
        var a = g.split(';');
        return a.length <= 3 ? g : a.slice(0, 3).join(';') + '… 共 ' + a.length + ' 个';
    }

    /** 分页只数没折叠的行（折叠的一层只占一行：它的标题）；keepKey：翻到这一层所在的页（点折叠时） */
    function layout(keepKey) {
        shown = [];
        var seen = {}, curr = 1, found = false;
        for (var i = 0; i < rows.length; i++) {
            var k = rows[i].layer + ':' + rows[i].level;
            if (folded[k]) {
                if (seen[k]) continue;
                seen[k] = 1;
            }
            if (keepKey === k && !found) {
                found = true;
                curr = Math.floor(shown.length / PAGE) + 1;
            }
            shown.push(i);
        }
        laypage.render({ elem: 'pager', count: shown.length, limit: PAGE, curr: curr, jump: function (o) { render((o.curr - 1) * PAGE); } });
    }

    function render(from) {
        var html = '', lastLayer = null, lastGroup = null, shade = 0;
        for (var s = from; s < Math.min(shown.length, from + PAGE); s++) {
            var i = shown[s], r = rows[i];
            var layerKey = r.layer + ':' + r.level;
            if (layerKey !== lastLayer) {
                var n = 0;
                for (var k = 0; k < rows.length; k++) if (rows[k].layer + ':' + rows[k].level === layerKey) n++;
                html += '<tr class="rv2-layer" data-key="' + layerKey + '"><td colspan="12">' + (folded[layerKey] ? '▸ ' : '▾ ') + LAYER_NAME[r.layer] + ' · ' + levelName(r.level) + '（' + n + ' 条）</td></tr>';
                lastLayer = layerKey;
                lastGroup = null;
            }
            if (folded[layerKey]) continue;
            var group = r.groupKeys || 'all';
            if (group !== lastGroup) { shade = 1 - shade; lastGroup = group; }
            // 国家、单价
            var codes = r.countryCodes || [];
            var country = codes.length === 0 ? '全部' : codes.length === 1 ? RV2.countryName(codes[0]) : RV2.countryName(codes[0]) + ' 等 ' + codes.length + ' 国';
            var custPrice = '', chPrices = [], chText = [];
            var cust = currentSsid();
            for (var c = 0; c < r.channels.length; c++) {
                var ch = r.channels[c];
                chText.push(RV2.esc(ch.name) + (ch.ssid ? '(' + ch.ssid + ')' : '(?)') + (ch.weight ? ' ' + ch.weight : ''));
                if (codes.length === 1) {
                    var p = RV2.price(ch.ssid, codes[0]);
                    var cp = cust ? RV2.price(cust, codes[0]) : '';
                    custPrice = cp;
                    chPrices.push(p !== '' && cp !== '' && parseFloat(p) > parseFloat(cp) ? '<span style="color:#FF5722">' + p + '</span>' : (p === '' ? '-' : p));
                }
            }
            if (codes.length === 1 && codes[0] === '1' && cust) {
                custPrice = '<a class="showUnit" data-i="' + i + '">查看单价</a>';
            }
            var cond = [];
            if (r.sender) cond.push('发送方 ' + r.sender);
            if (r.keywordId) cond.push('关键字 ' + r.keywordId);
            if (r.excludeSender) cond.push('排除发送方 ' + r.excludeSender);
            if (r.excludeKeywordId) cond.push('排除关键字 ' + r.excludeKeywordId);
            if (r.excludePhonePrefix) cond.push('排除号段 ' + r.excludePhonePrefix);
            var ops = '';
            if (canEdit) {
                ops += '<a class="edit" data-id="' + r.id + '" title="编辑"><i class="layui-icon">&#xe642;</i></a>';
                ops += '<a class="copy" data-id="' + r.id + '" title="复制为新规则"><i class="layui-icon">&#xe654;</i></a>';
                if (r.status !== 3) ops += '<a class="del" data-id="' + r.id + '" title="删除（发布后生效）"><i class="layui-icon">&#xe640;</i></a>';
                if (r.status !== 0) ops += '<a class="revert" data-id="' + r.id + '" title="撤销未发布的修改">撤销</a>';
            }
            html += '<tr class="' + (shade ? 'rv2-g1' : '') + '"' + (r.remark ? ' title="' + RV2.esc(r.remark) + '"' : '') + '>' +
                '<td>' + (i + 1) + '</td><td>' + LAYER_NAME[r.layer] + ' ' + levelName(r.level) + '</td><td>' + RV2.esc(country) + '</td>' +
                '<td title="' + RV2.esc(r.groupKeys) + '">' + RV2.esc(groupsText(r.groupKeys)) + '</td><td>' + r.priority + '</td>' +
                '<td>' + RV2.esc(cond.join('；')) + '</td><td>' + chText.join('<br>') + (r.channels.length > 1 && r.relayMode === 'rr' ? '<br>（轮流）' : '') + '</td>' +
                '<td>' + (custPrice === '' ? '-' : custPrice) + '</td><td>' + (chPrices.length ? chPrices.join('<br>') : '-') + '</td>' +
                '<td>' + RV2.esc(r.templateId || '') + (r.templateBySender ? '（按发送方）' : '') + '</td>' +
                '<td style="' + RV2.statusColor(r.statusText) + '">' + RV2.esc(r.statusText) + '</td><td>' + ops + '</td></tr>';
        }
        $('#rows').html(html || '<tr><td colspan="12">没有规则</td></tr>');
    }

    function currentSsid() {
        var opt = $('#file option:selected').text();
        var m = /\((\d+)\)/.exec(opt);
        return m ? m[1] : null;
    }

    $('#rows').on('click', '.rv2-layer', function () {
        var k = $(this).data('key');
        folded[k] = !folded[k];
        layout(k);
    });
    $('#rows').on('click', '.edit', function () { openEdit($(this).data('id'), false); });
    $('#rows').on('click', '.copy', function () { openEdit($(this).data('id'), true); });
    $('#add').on('click', function () {
        if (!current) { layer.msg('先选文件'); return; }
        openEdit(0, false);
    });
    $('#rows').on('click', '.del', function () {
        var id = $(this).data('id');
        layer.confirm('删除这条规则？发布后才从网关上去掉。', function (idx) {
            RV2.api('POST', '/rule/delete', { id: id, updatedAt: RV2.updatedAtOf(rows, id) }, function () { layer.close(idx); changed(); });
        });
    });
    $('#rows').on('click', '.revert', function () {
        var id = $(this).data('id');
        RV2.api('POST', '/rule/revert', { id: id, updatedAt: RV2.updatedAtOf(rows, id) }, function (d, res) { layer.msg(res.message || '已撤销'); changed(); });
    });
    $('#rows').on('click', '.showUnit', function () {
        var r = rows[$(this).data('i')], cust = currentSsid();
        var h = '<table class="layui-table" style="margin:10px"><tr><th></th><th>美国</th><th>加拿大</th></tr>';
        var p = RV2.priceBySn;
        h += '<tr><td>客户</td><td>' + p(cust, 'US') + '</td><td>' + p(cust, 'CA') + '</td></tr>';
        for (var c = 0; c < r.channels.length; c++) h += '<tr><td>' + RV2.esc(r.channels[c].name) + '</td><td>' + p(r.channels[c].ssid, 'US') + '</td><td>' + p(r.channels[c].ssid, 'CA') + '</td></tr>';
        layer.open({ type: 1, title: '单价', area: ['500px', '300px'], content: h + '</table>' });
    });
    $('#import').on('click', function () {
        if (!current) { layer.msg('先选文件'); return; }
        RV2.importFlow(current, changed);
    });
    $('#publish').on('click', function () {
        if (!current) { layer.msg('先选文件'); return; }
        RV2.publishFlow(current, changed);
    });
    $('#syncUnit').on('click', function () {
        $.ajax({ type: 'GET', url: globalHost + '/api/v1/admin/routing/syncUnitPrice', dataType: 'json',
            headers: { 'Content-Type': 'application/json;charset=utf-8', 'Authorization': localStorage.getItem('token') },
            success: function () { layer.alert('同步价格完成', { icon: 6 }); },
            error: function () { layer.alert('同步中请5分钟后查看', { icon: 2 }); } });
    });

    function openEdit(id, copy) {
        var url = './routing-v2-edit.html?gw=' + encodeURIComponent(RV2.gw) + '&file=' + encodeURIComponent(current) + '&id=' + id + (copy ? '&copy=1' : '');
        x_admin_show(id && !copy ? '修改规则' : '新增规则', url, 760, 680);
    }

    // 编辑窗口保存后刷新
    window.RV2Page = { reload: changed };
});
