/*
 * 号码规则的新增 / 修改（docs/Portal新版路由页面设计.md 5.4）：number-routing-v2-edit.html?file={客户}_num&id=规则id（0 新增）。
 * 先保存规则，再处理号码：后端先检查（有效 / 重复 / 格式错误 / 同优先级冲突 / 总数上限），确认后才写入。
 */
layui.use(['layer', 'form'], function () {
    var form = layui.form;
    var file = decodeURIComponent((/[?&]file=([^&]+)/.exec(location.search) || [])[1] || '');
    var id = parseInt((/[?&]id=(\d+)/.exec(location.search) || [])[1] || '0', 10);
    var fileText = null;   // 上传文件的内容（不放进文本框）
    var loaded = null;     // 打开时读到的规则（保存时带上它的修改时间）

    RV2.loadBase(function () {
        if (!id) {
            addRelayRow('', '');
            $('#modes input[value!=append]').prop('disabled', true);
            form.render();
            return;
        }
        RV2.api('GET', '/rules', { file: file }, function (r) {
            for (var k = 0; k < r.rules.length; k++) if (r.rules[k].id === id) { loaded = r.rules[k]; fill(loaded); }
            form.render();
        });
    });

    function fill(r) {
        $('#priority').val(r.priority);
        $('input[name=mode][value=' + r.relayMode + ']').prop('checked', true);
        for (var i = 0; i < r.channels.length; i++) addRelayRow(r.channels[i].name, r.channels[i].weight || '');
        var f = ['sender', 'excludeSender', 'keywordId', 'excludeKeywordId', 'templateId', 'remark'];
        for (var j = 0; j < f.length; j++) $('input[name=' + f[j] + ']').val(r[f[j]] || '');
        $('input[name=templateBySender]').prop('checked', r.templateBySender === 1);
        $('#count').text('现有 ' + (r.numberCount || 0) + ' 个');
        modeChanged();
    }

    function addRelayRow(name, weight) {
        var opts = '<option value=""></option>';
        for (var i = 0; i < RV2.base.dc.length; i++) {
            var n = RV2.base.dc[i].customerName;
            opts += '<option value="' + RV2.esc(n) + '"' + (n === name ? ' selected' : '') + '>' + RV2.esc(n) + ' (' + RV2.base.dc[i].ssid + ')</option>';
        }
        if (name && !RV2.base.dcByName[name]) opts += '<option value="' + RV2.esc(name) + '" selected>' + RV2.esc(name) + '（不在通道列表）</option>';
        $('#relays').append('<div class="relayRow" style="margin-top:5px"><div class="layui-input-inline" style="width:260px"><select class="rch" lay-search="">' + opts +
            '</select></div><div class="layui-input-inline rw" style="width:80px"><input class="layui-input rweight" placeholder="权重" value="' + RV2.esc(weight) +
            '"></div><button type="button" class="layui-btn layui-btn-xs layui-btn-danger rdel">删</button></div>');
        modeChanged();
        form.render('select');
    }

    function modeChanged() {
        var mode = $('input[name=mode]:checked').val();
        $('.rw').toggle(mode === 'weight');
        $('#addRelay').toggle(mode !== 'single');
        $('.rdel').toggle(mode !== 'single');
        if (mode === 'single') $('.relayRow:gt(0)').remove();
    }
    form.on('radio(mode)', modeChanged);
    $('#addRelay').on('click', function () { addRelayRow('', ''); });
    $('#relays').on('click', '.rdel', function () { $(this).closest('.relayRow').remove(); });

    $('#nfile').on('change', function () {
        var f = this.files[0];
        if (!f) { fileText = null; $('#nfileInfo').text(''); return; }
        var rd = new FileReader();
        rd.onload = function () {
            fileText = rd.result;
            $('#nfileInfo').text(f.name + '：' + fileText.split(/\r?\n/).filter(function (x) { return $.trim(x); }).length + ' 行');
        };
        rd.readAsText(f);
    });

    function relayText() {
        var mode = $('input[name=mode]:checked').val(), parts = [];
        $('.relayRow').each(function () {
            var n = $(this).find('.rch').val();
            if (n) parts.push(mode === 'weight' ? n + ':' + $.trim($(this).find('.rweight').val()) : n);
        });
        return parts.join(',');
    }

    function close() {
        if (parent.RV2Page) parent.RV2Page.reload();
        parent.layer.close(parent.layer.getFrameIndex(window.name));
    }

    /** 号码：先检查，确认后写入 */
    function numbers(ruleId) {
        var text = fileText || $('#nums').val();
        if (!$.trim(text)) { close(); return; }
        if (!fileText && text.split(/\r?\n/).length > 5000) { $('#msg').text('文本框最多 5000 行，更多号码用文件'); return; }
        var mode = $('input[name=nmode]:checked').val();
        var body = { rule: ruleId, mode: mode, text: text, confirm: false };
        RV2.api('POST', '/number/upload', body, function (r) {
            var h = '<div style="padding:15px">有效 ' + r.valid + ' 个' + (r.duplicate ? '，规则里已有 ' + r.duplicate + ' 个' : '') + (r.missing ? '，规则里没有 ' + r.missing + ' 个' : '') +
                (r.bad ? '，<span style="color:#FF5722">格式错误 ' + r.bad + ' 行</span>' : '') + '<br>将新增 ' + r.toAdd + ' 个、删除 ' + r.toDelete + ' 个，之后共 ' + r.total + ' 个';
            if (r.bad) h += '<div style="color:#999;max-height:80px;overflow:auto">' + r.badLines.map(RV2.esc).join('<br>') + '</div>';
            if (r.errors.length) h += '<div style="color:#FF5722;margin-top:8px">' + r.errors.map(RV2.esc).join('<br>') + '<br>改正后再保存号码。</div>';
            h += '</div>';
            var ok = !r.errors.length && (r.toAdd || r.toDelete);
            layer.open({
                type: 1, title: '号码检查', area: ['560px', '360px'], content: h, btn: ok ? ['确认写入', '取消'] : ['关闭'],
                yes: function (idx) {
                    if (!ok) { layer.close(idx); close(); return; }
                    body.confirm = true;
                    RV2.api('POST', '/number/upload', body, function (s) {
                        layer.close(idx);
                        if (s.saved) close();
                        else $('#msg').html((s.errors || []).map(RV2.esc).join('<br>'));
                    });
                }
            });
        });
    }

    form.on('submit(save)', function (d) {
        var v = d.field;
        var body = {
            id: id, file: file, layer: 'number', level: 0, priority: parseInt(v.priority, 10), relay: relayText(),
            sender: v.sender, excludeSender: v.excludeSender, keywordId: v.keywordId, excludeKeywordId: v.excludeKeywordId,
            templateId: v.templateId, templateBySender: v.templateBySender ? 1 : 0, remark: v.remark
        };
        // 打开时读到的修改时间：别人在这之后改过，就不保存（docs/Portal新版路由页面优化.md 3）
        if (loaded) body.updatedAt = loaded.updatedAt;
        RV2.api('POST', '/rule/save', body, function (r) {
            if (r.errors && r.errors.length) {
                $('#msg').html(r.errors.map(RV2.esc).join('<br>'));
                return;
            }
            id = r.id;
            numbers(r.id);
        });
        return false;
    });
    $('#cancel').on('click', function () { parent.layer.close(parent.layer.getFrameIndex(window.name)); });
});
