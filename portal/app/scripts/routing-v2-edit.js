/*
 * 路由规则的新增 / 修改（docs/Portal新版路由页面设计.md 5.2），在 routing-v2.html 里用 x_admin_show 打开：
 * routing-v2-edit.html?file=客户名&id=规则id（0 新增）&copy=1（复制为新规则）。保存时后端做第 7 节的检查。
 */
layui.use(['layer', 'form'], function () {
    var form = layui.form;
    var q = {};
    location.search.replace(/^\?/, '').split('&').forEach(function (kv) {
        var p = kv.split('=');
        if (p[0]) q[p[0]] = decodeURIComponent(p[1] || '');
    });
    var file = q.file, id = parseInt(q.id || '0', 10), copy = q.copy === '1';
    var rules = [], rule = null, ossid = null;

    for (var l = 0; l <= 10; l++) $('#level').append('<option value="' + l + '">' + (l === 0 ? '主路由' : '备份 ' + l + ' 级') + '</option>');

    RV2.loadBase(function (b) {
        var seen = {};
        $('#pcountry').append('<option value="">按国家填前缀</option>');
        $('#ocountry').append('<option value="">国家</option>');
        for (var i = 0; i < b.countries.length; i++) {
            var c = b.countries[i];
            if (seen[c.sn]) continue;
            seen[c.sn] = 1;
            $('#pcountry').append('<option value="' + c.sn + '">' + RV2.esc(c.name) + '</option>');
            $('#ocountry').append('<option value="' + c.sn + '">' + RV2.esc(c.name) + '</option>');
        }
        RV2.api('GET', '/rules', { file: file }, function (r) {
            rules = r.rules;
            ossid = r.ossid;
            for (var k = 0; k < rules.length; k++) if (rules[k].id === id) rule = rules[k];
            if (rule) fill(rule);
            else addRelayRow('', '');
            showLayer();
            form.render();
            used();
        });
    });

    function fill(r) {
        $('input[name=layer][value=' + r.layer + ']').prop('checked', true);
        if (!copy) $('#layerBox input[name=layer]').prop('disabled', true);   // 不能改层（删掉后新增）
        $('#level').val(r.level);
        if (r.layer === 'op') $('#opids').val(r.groupKeys);
        else $('#prefixes').val(r.groupKeys);
        $('#priority').val(r.priority);
        $('input[name=mode][value=' + r.relayMode + ']').prop('checked', true);
        for (var i = 0; i < r.channels.length; i++) addRelayRow(r.channels[i].name, r.channels[i].weight || '');
        var f = ['sender', 'excludeSender', 'keywordId', 'excludeKeywordId', 'excludePhonePrefix', 'templateId', 'remark'];
        for (var j = 0; j < f.length; j++) $('input[name=' + f[j] + ']').val(r[f[j]] || '');
        $('input[name=templateBySender]').prop('checked', r.templateBySender === 1);
        modeChanged();
    }

    function layerVal() { return $('input[name=layer]:checked').val(); }

    function showLayer() {
        var op = layerVal() === 'op';
        $('#prefixBox').toggle(!op);
        $('#opBox').toggle(op);
        $('#exclPrefixBox').toggle(!op);
    }

    form.on('radio(layer)', function () { showLayer(); used(); });
    form.on('select(level)', used);
    $('#priority, #prefixes, #opids').on('change', used);

    // 按国家填前缀：这个国家的全部国家码（一个国家多个国家码时一条规则写多个前缀）
    form.on('select(pcountry)', function (d) {
        if (!d.value) return;
        var codes = [];
        for (var i = 0; i < RV2.base.countries.length; i++) if (RV2.base.countries[i].sn === d.value) codes.push(RV2.base.countries[i].countryCode);
        var cur = $('#prefixes').val().split(';').filter(function (x) { return x && x !== 'all'; });
        for (var j = 0; j < codes.length; j++) if (cur.indexOf(codes[j]) < 0) cur.push(codes[j]);
        $('#prefixes').val(cur.join(';'));
        used();
        priceHint();
    });

    form.on('select(ocountry)', function (d) {
        $('#oop').empty().append('<option value="">运营商</option>');
        for (var i = 0; i < RV2.base.countries.length; i++) {
            var c = RV2.base.countries[i];
            if (c.sn !== d.value) continue;
            $('#oop').append('<option value="' + (parseInt(c.countryCode, 10) * 10000) + '">国家级（' + RV2.esc(c.name) + '所有运营商）</option>');
            for (var t = 0; c.opList && t < c.opList.length; t++) {
                $('#oop').append('<option value="' + c.opList[t].id + '">' + RV2.esc(c.opList[t].operatorShortName) + ' (' + c.opList[t].id + ')</option>');
            }
        }
        $('#oop').append('<option value="-2">所有运营商（-2）</option>');
        form.render('select');
    });
    form.on('select(oop)', function (d) {
        if (!d.value) return;
        var cur = $('#opids').val().split(';').filter(function (x) { return x; });
        if (cur.indexOf(d.value) < 0) cur.push(d.value);
        $('#opids').val(cur.join(';'));
        used();
    });

    // ---- 通道 ----

    function addRelayRow(name, weight) {
        var opts = '<option value=""></option>';
        for (var i = 0; i < RV2.base.dc.length; i++) {
            var n = RV2.base.dc[i].customerName;
            opts += '<option value="' + RV2.esc(n) + '"' + (n === name ? ' selected' : '') + '>' + RV2.esc(n) + ' (' + RV2.base.dc[i].ssid + ')</option>';
        }
        if (name && !RV2.base.dcByName[name]) opts += '<option value="' + RV2.esc(name) + '" selected>' + RV2.esc(name) + '（不在通道列表）</option>';
        var row = $('<div class="relayRow" style="margin-top:5px"><div class="layui-input-inline" style="width:260px"><select class="rch" lay-filter="rch" lay-search="">' + opts +
            '</select></div><div class="layui-input-inline rw" style="width:80px"><input class="layui-input rweight" placeholder="权重" value="' + RV2.esc(weight) +
            '"></div><button type="button" class="layui-btn layui-btn-xs layui-btn-danger rdel">删</button></div>');
        $('#relays').append(row);
        modeChanged();
        form.render('select');
    }

    function modeChanged() {
        var mode = $('input[name=mode]:checked').val();
        $('.rw').toggle(mode === 'weight');
        $('#addRelay').toggle(mode !== 'single');
        $('.rdel').toggle(mode !== 'single');
        if (mode === 'single') $('.relayRow:gt(0)').remove();
        priceHint();
    }

    form.on('radio(mode)', modeChanged);
    form.on('select(rch)', priceHint);
    $('#addRelay').on('click', function () { addRelayRow('', ''); });
    $('#relays').on('click', '.rdel', function () { $(this).closest('.relayRow').remove(); priceHint(); });

    function relayText() {
        var mode = $('input[name=mode]:checked').val(), parts = [];
        $('.relayRow').each(function () {
            var n = $(this).find('.rch').val();
            if (!n) return;
            parts.push(mode === 'weight' ? n + ':' + $.trim($(this).find('.rweight').val()) : n);
        });
        return parts.join(',');
    }

    /** 只有一个国家时显示客户价和每个通道的价 */
    function priceHint() {
        var pre = $('#prefixes').val().split(';').filter(function (x) { return x && x !== 'all'; });
        var codes = {};
        for (var i = 0; i < pre.length; i++) {
            for (var len = Math.min(pre[i].length, 7); len > 0; len--) {
                if (RV2.base.byCode[pre[i].substr(0, len)]) { codes[pre[i].substr(0, len)] = 1; break; }
            }
        }
        var list = Object.keys(codes);
        if (layerVal() === 'op' || list.length !== 1 || !ossid) { $('#priceHint').html(''); return; }
        var cc = list[0], cp = RV2.price(ossid, cc), s = '客户价 ' + (cp || '-');
        $('.relayRow .rch').each(function () {
            var d = RV2.base.dcByName[$(this).val()];
            if (!d) return;
            var p = RV2.price(d.ssid, cc);
            s += ' · ' + RV2.esc(d.customerName) + ' ' + (p || '-') + (p && cp && parseFloat(p) > parseFloat(cp) ? ' <span style="color:#FF5722">⚠ 高于客户价</span>' : '');
        });
        $('#priceHint').html(s);
    }

    /** 本组已用的优先级（同层、同级、分组有交集的其他规则） */
    function used() {
        var layer = layerVal(), level = parseInt($('#level').val() || '0', 10);
        var mine = (layer === 'op' ? $('#opids').val() : $('#prefixes').val() || 'all').split(';').filter(function (x) { return x; });
        var u = {};
        for (var i = 0; i < rules.length; i++) {
            var r = rules[i];
            if ((!copy && r.id === id) || r.status === 3 || r.layer !== layer || r.level !== level) continue;
            var g = (r.groupKeys || 'all').split(';');
            for (var k = 0; k < g.length; k++) if (mine.indexOf(g[k]) >= 0) u[r.priority] = 1;
        }
        var list = Object.keys(u).sort(function (a, b) { return a - b; });
        $('#used').text('1～100，小的先匹配；只在同一分组里比较' + (list.length ? '。本组已用：' + list.join(', ') : ''));
        priceHint();
    }

    form.on('submit(save)', function (d) {
        var v = d.field;
        var body = {
            id: copy ? 0 : id, file: file, layer: layerVal(), level: parseInt(v.level, 10),
            groupKeys: layerVal() === 'op' ? $('#opids').val() : $('#prefixes').val(),
            priority: parseInt(v.priority, 10), relay: relayText(),
            sender: v.sender, excludeSender: v.excludeSender, keywordId: v.keywordId, excludeKeywordId: v.excludeKeywordId,
            excludePhonePrefix: layerVal() === 'op' ? '' : v.excludePhonePrefix, templateId: v.templateId,
            templateBySender: v.templateBySender ? 1 : 0, remark: v.remark
        };
        // 打开时读到的修改时间：别人在这之后改过，就不保存（docs/Portal新版路由页面优化.md 3）
        if (!copy && rule) body.updatedAt = rule.updatedAt;
        RV2.api('POST', '/rule/save', body, function (r) {
            if (r.errors && r.errors.length) {
                $('#msg').html(r.errors.map(RV2.esc).join('<br>'));
                return;
            }
            var done = function () {
                if (parent.RV2Page) parent.RV2Page.reload();
                parent.layer.close(parent.layer.getFrameIndex(window.name));
            };
            if (r.warnings && r.warnings.length) layer.alert('已保存（待发布）。提示：<br>' + r.warnings.map(RV2.esc).join('<br>'), { icon: 0 }, done);
            else done();
        });
        return false;
    });
    $('#cancel').on('click', function () { parent.layer.close(parent.layer.getFrameIndex(window.name)); });
});
