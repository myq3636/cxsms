/*
 * 号码路由（新版，docs/Portal新版路由页面设计.md 5.4）：号码文件 {客户}_num。一条规则只占一行，号码单独分页查看；
 * 号码的追加 / 删除 / 替换在编辑窗口里（number-routing-v2-edit.html）。
 */
layui.use(['layer', 'form', 'laypage', 'element'], function () {
    var form = layui.form, laypage = layui.laypage, element = layui.element;
    var customer = null, rows = [], canEdit = false, ossid = null;
    var preset = (/[?&]customer=([^&]+)/.exec(location.search) || [])[1];

    function file() { return customer + '_num'; }

    RV2.loadBase(function (b) {
        $('#channel').append('<option value=""></option>');
        for (var j = 0; j < b.dc.length; j++) $('#channel').append('<option value="' + RV2.esc(b.dc[j].customerName) + '">' + RV2.esc(b.dc[j].customerName) + ' (' + b.dc[j].ssid + ')</option>');
        RV2.api('GET', '/files', {}, function (f) {
            canEdit = f.canEdit;
            if (!canEdit) $('.rv2-edit-only').hide();
            // 换网关：清空当前客户，取那套网关的客户（docs/Portal路由页面多网关设计.md 2.6）
            RV2.gatewayBox(f, function () {
                customer = null;
                preset = null;
                rows = [];
                $('#rows').html('');
                $('#bar').html('');
                RV2.api('GET', '/files', {}, fillCustomers);
            });
            fillCustomers(f);
            if (preset) { customer = decodeURIComponent(preset); load(); }
        });
    });

    form.on('select(customer)', function (d) { customer = d.value || null; load(); });

    function fillCustomers(f) {
        $('#customer').empty().append('<option value=""></option>');
        for (var k = 0; k < f.customers.length; k++) {
            var c = f.customers[k];
            $('#customer').append('<option value="' + RV2.esc(c.file) + '"' + (preset && decodeURIComponent(preset) === c.file ? ' selected' : '') + '>' +
                RV2.esc(customerText(c)) + '</option>');
        }
        form.render();
    }

    function customerText(c) {
        return c.file + ' (' + c.ssid + ')' + (c.numberPending > 0 ? ' · ' + c.numberPending + ' 条待发布' : '');
    }

    /** 下拉框里的“N 条待发布”在改动之后重新取，docs/Portal新版路由页面优化.md 9 */
    function changed() {
        load();
        RV2.api('GET', '/files', {}, function (f) {
            var t = {};
            for (var k = 0; k < f.customers.length; k++) t[f.customers[k].file] = customerText(f.customers[k]);
            $('#customer option').each(function () {
                var v = $(this).val();
                if (v && t[v] !== undefined) $(this).text(t[v]);
            });
            form.render('select');
        }, function () { });
    }
    form.on('submit(search)', function () { load(); return false; });
    element.on('tab(rv2Tabs)', function (d) { if (d.index === 1 && customer) RV2.historyTab(file(), $('#historyTab'), canEdit, changed); });

    function load() {
        if (!customer) return;
        RV2.api('GET', '/rules', { file: file(), number: $('#number').val(), channel: $('#channel').val() }, function (r) {
            canEdit = r.canEdit;
            rows = r.rules;
            ossid = r.ossid;
            $('#bar').html('共 ' + rows.length + ' 条规则、' + r.numberTotal + ' 个号码（上限 50000）· ' + (r.firstPublish ? '这里还没发布过 · ' : '') + RV2.coreLine(r.cores) +
                (r.warnings ? '<div style="color:#FF5722">网关加载时忽略的配置：' + RV2.esc(r.warnings) + '</div>' : ''));
            render();
        });
    }

    function render() {
        var html = '';
        for (var i = 0; i < rows.length; i++) {
            var r = rows[i], codes = r.countryCodes || [];
            var country = codes.length === 0 ? '-' : codes.length === 1 ? RV2.countryName(codes[0]) : RV2.countryName(codes[0]) + ' 等 ' + codes.length + ' 国';
            var chText = [], chPrice = [];
            for (var c = 0; c < r.channels.length; c++) {
                var ch = r.channels[c];
                chText.push(RV2.esc(ch.name) + (ch.ssid ? '(' + ch.ssid + ')' : '(?)') + (ch.weight ? ' ' + ch.weight : ''));
                if (codes.length === 1) {
                    var p = RV2.price(ch.ssid, codes[0]), cp = ossid ? RV2.price(ossid, codes[0]) : '';
                    chPrice.push(p !== '' && cp !== '' && parseFloat(p) > parseFloat(cp) ? '<span style="color:#FF5722">' + p + '</span>' : (p || '-'));
                }
            }
            var cond = [];
            if (r.sender) cond.push('发送方 ' + r.sender);
            if (r.keywordId) cond.push('关键字 ' + r.keywordId);
            if (r.excludeSender) cond.push('排除发送方 ' + r.excludeSender);
            if (r.excludeKeywordId) cond.push('排除关键字 ' + r.excludeKeywordId);
            var ops = '<a class="view" data-i="' + i + '">号码</a>';
            if (canEdit) {
                ops += '<a class="edit" data-id="' + r.id + '" title="编辑、增删号码"><i class="layui-icon">&#xe642;</i></a>';
                if (r.status !== 3) ops += '<a class="del" data-id="' + r.id + '" title="删除（发布后生效）"><i class="layui-icon">&#xe640;</i></a>';
                if (r.status !== 0) ops += '<a class="revert" data-id="' + r.id + '">撤销</a>';
            }
            html += '<tr' + (r.remark ? ' title="' + RV2.esc(r.remark) + '"' : '') + '><td>' + (i + 1) + '</td><td>' + RV2.esc(country) + '</td>' +
                '<td>' + (r.numberCount || 0).toLocaleString() + ' 个 <a class="view" data-i="' + i + '">[查看]</a></td><td>' + r.priority + '</td>' +
                '<td>' + RV2.esc(cond.join('；')) + '</td><td>' + chText.join('<br>') + (r.channels.length > 1 && r.relayMode === 'rr' ? '<br>（轮流）' : '') + '</td>' +
                '<td>' + (chPrice.length ? chPrice.join('<br>') : '-') + '</td><td>' + RV2.esc(r.templateId || '') + '</td>' +
                '<td style="' + RV2.statusColor(r.statusText) + '">' + RV2.esc(r.statusText) + '</td><td>' + ops + '</td></tr>';
        }
        $('#rows').html(html || '<tr><td colspan="10">没有号码路由</td></tr>');
    }

    // ---- 查看号码（分页、搜索、只看未生效、导出）----

    $('#rows').on('click', '.view', function () {
        var r = rows[$(this).data('i')];
        var box = layer.open({
            type: 1, title: '规则 #' + r.id + ' 的号码（共 ' + (r.numberCount || 0) + ' 个）', area: ['640px', '620px'],
            content: '<div style="padding:10px"><form class="layui-form" lay-filter="nv"><div class="layui-inline"><input id="nq" class="layui-input" placeholder="号码前缀" style="width:180px"></div> ' +
                '<div class="layui-inline"><input type="checkbox" id="ni" title="只看未生效" lay-skin="primary" lay-filter="ni"></div> ' +
                '<button type="button" class="layui-btn layui-btn-sm" id="ns">搜索</button> <button type="button" class="layui-btn layui-btn-sm layui-btn-primary" id="ne">导出 txt</button></form>' +
                '<table class="layui-table"><thead><tr><th>号码</th><th>国家</th><th>状态</th></tr></thead><tbody id="nrows"></tbody></table><div id="npager"></div></div>',
            success: function () {
                form.render(null, 'nv');
                var page = function (p) {
                    RV2.api('GET', '/number/numbers', { rule: r.id, q: $('#nq').val(), page: p, size: 50, onlyInactive: $('#ni').is(':checked') }, function (d) {
                        var h = '';
                        for (var i = 0; i < d.rows.length; i++) {
                            h += '<tr><td>' + d.rows[i].number + '</td><td>' + RV2.esc(d.rows[i].country || '-') + '</td><td style="' + RV2.statusColor(d.rows[i].status) + '">' + d.rows[i].status + '</td></tr>';
                        }
                        $('#nrows').html(h || '<tr><td colspan="3">没有号码</td></tr>');
                        laypage.render({ elem: 'npager', count: d.total, limit: 50, curr: p, jump: function (o, first) { if (!first) page(o.curr); } });
                    });
                };
                page(1);
                $('#ns').on('click', function () { page(1); });
                form.on('checkbox(ni)', function () { page(1); });
                $('#ne').on('click', function () {
                    RV2.api('GET', '/number/export', { rule: r.id }, function (text) {
                        var a = document.createElement('a');
                        a.href = URL.createObjectURL(new Blob([text], { type: 'text/plain' }));
                        a.download = customer + '_rule' + r.id + '_numbers.txt';
                        document.body.appendChild(a);
                        a.click();
                        document.body.removeChild(a);
                    });
                });
            }
        });
    });

    $('#rows').on('click', '.edit', function () { openEdit($(this).data('id')); });
    $('#add').on('click', function () {
        if (!customer) { layer.msg('先选客户'); return; }
        openEdit(0);
    });
    $('#rows').on('click', '.del', function () {
        var id = $(this).data('id');
        layer.confirm('删除这条规则（连同它的号码）？发布后才从网关上去掉。', function (idx) {
            RV2.api('POST', '/rule/delete', { id: id, updatedAt: RV2.updatedAtOf(rows, id) }, function () { layer.close(idx); changed(); });
        });
    });
    $('#rows').on('click', '.revert', function () {
        var id = $(this).data('id');
        RV2.api('POST', '/rule/revert', { id: id, updatedAt: RV2.updatedAtOf(rows, id) }, function (d, res) { layer.msg(res.message || '已撤销'); changed(); });
    });
    $('#import').on('click', function () {
        if (!customer) { layer.msg('先选客户'); return; }
        RV2.importFlow(file(), changed);
    });
    $('#publish').on('click', function () {
        if (!customer) { layer.msg('先选客户'); return; }
        RV2.publishFlow(file(), changed);
    });

    function openEdit(id) {
        x_admin_show(id ? '修改号码规则' : '新增号码规则', './number-routing-v2-edit.html?gw=' + encodeURIComponent(RV2.gw) + '&file=' + encodeURIComponent(file()) + '&id=' + id, 760, 700);
    }

    window.RV2Page = { reload: changed };
});
