layui.config({
    base: '../scripts/'
}).extend({
    soulTable: 'soulTable',
    tableChild: 'tableChild',
    tableMerge: 'tableMerge',
    tableFilter: 'tableFilter'
});

layui.use(['laypage', 'form', 'table', 'soulTable'], function() {
    var form = layui.form;
    var table = layui.table,
        tableMerge = layui.soulTable;

    // =============================================
    //  1. 同步日志表格
    // =============================================
    loadSyncLogs();

    function loadSyncLogs() {
        $.ajax({
            type: 'POST',
            url: globalHost + '/api/v1/admin/sender/ssir/log/list',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    renderSyncLogTable(res.data || []);
                } else {
                    layer.msg('同步日志加载失败', {icon: 5});
                }
            },
            error: function() {
                layer.msg('同步日志加载异常', {icon: 2});
            }
        });
    }

    function renderSyncLogTable(data) {
        table.render({
            elem: '#syncLogTable'
            ,height: 500
            ,page: true
            ,limit: 30
            ,cellMinWidth: 'auto'
            ,data: data
            ,cols: [[
                {field: 'seq', title: '序号', type: 'numbers', width: '5%'},
                {field: 'syncTime', title: '同步时间', width: '12%'},
                {field: 'triggerType', title: '触发方式', width: '7%', templet: function(d) {
                    return d.triggerType === 'MANUAL'
                        ? '<span style="color:#1E9FFF">手动</span>'
                        : '<span style="color:#999">自动</span>';
                }},
                {field: 'triggerUser', title: '触发人', width: '8%', templet: function(d) {
                    return d.triggerUser || '-';
                }},
                {field: 'success', title: '状态', width: '6%', templet: function(d) {
                    return d.success
                        ? '<span style="color:green">成功</span>'
                        : '<span style="color:red">失败</span>';
                }},
                {field: 'totalFetched', title: 'API获取数', width: '8%'},
                {field: 'whitelistAdded', title: '白名单新增', width: '8%'},
                {field: 'whitelistDeleted', title: '白名单删除', width: '8%'},
                {field: 'opaWhitelistAdded', title: 'OPA新增', width: '8%'},
                {field: 'blacklistAdded', title: '黑名单新增', width: '8%'},
                {field: 'durationMs', title: '耗时(ms)', width: '7%'},
                {field: 'dingdingSent', title: '钉钉告警', width: '7%', templet: function(d) {
                    return d.dingdingSent ? '<span style="color:#FF5722">已发</span>' : '-';
                }},
                {field: 'errorMsg', title: '错误信息', minWidth: '8%', templet: function(d) {
                    return d.errorMsg || '-';
                }}
            ]]
            ,done: function () {
                tableMerge.render(this)
            }
        });
    }

    // =============================================
    //  2. 手动同步按钮
    // =============================================
    $('#btnSsirSync').click(function() {
        layer.confirm('确认手动执行 SSIR 同步？', {icon: 3, title: '确认'}, function(index) {
            layer.close(index);
            var loadIdx = layer.load(1, {shade: [0.3, '#000']});
            $('#syncStatus').text('同步中...');
            $.ajax({
                type: 'POST',
                url: globalHost + '/api/v1/admin/sender/ssir/sync',
                dataType: 'json',
                headers: {
                    'Content-Type': 'application/json;charset=utf-8',
                    'Authorization': localStorage.getItem('token')
                },
                success: function(res) {
                    layer.close(loadIdx);
                    if (res.code === 200) {
                        var d = res.data;
                        layer.msg('同步成功! 新增:' + d.whitelistAdded + ' 删除:' + d.whitelistDeleted, {icon: 1, time: 3000});
                        $('#syncStatus').html('<span style="color:green">上次同步成功 ' + d.syncTime + '</span>');
                        loadSyncLogs();
                        loadSenderRegistry();
                        loadPaList();
                    } else {
                        layer.msg(res.message || '同步失败', {icon: 5, time: 3000});
                        $('#syncStatus').html('<span style="color:red">同步失败</span>');
                        loadSyncLogs();
                    }
                },
                error: function() {
                    layer.close(loadIdx);
                    layer.msg('同步请求异常', {icon: 2});
                    $('#syncStatus').html('<span style="color:red">同步异常</span>');
                    loadSyncLogs();
                }
            });
        });
    });

    // =============================================
    //  3. Sender 注册列表
    // =============================================
    loadSenderRegistry();

    function loadSenderRegistry(searchParams) {
        $.ajax({
            type: 'POST',
            url: globalHost + '/api/v1/admin/sender/ssir/registry/list',
            data: JSON.stringify(searchParams || {}),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    renderSenderRegistryTable(res.data || []);
                }
            },
            error: function() {
                layer.msg('Sender注册列表加载异常', {icon: 2});
            }
        });
    }

    function renderSenderRegistryTable(data) {
        table.render({
            elem: '#senderRegistryTable'
            ,height: 500
            ,page: true
            ,limit: 30
            ,cellMinWidth: 'auto'
            ,data: data
            ,cols: [[
                {field: 'seq', title: '序号', type: 'numbers', width: '5%'},
                {field: 'senderId', title: 'Sender ID', width: '15%'},
                {field: 'sidrId', title: 'SIDR编号', width: '12%', templet: function(d) {
                    return d.sidrId || '-';
                }},
                {field: 'sidoName', title: 'SIDO组织', width: '20%', templet: function(d) {
                    return d.sidoName || '-';
                }},
                {field: 'thirdParties', title: '授权第三方', width: '15%', templet: function(d) {
                    return d.thirdParties || '-';
                }},
                {field: 'source', title: '数据来源', width: '10%', templet: function(d) {
                    return d.source === 'OPA_AUTH'
                        ? '<span style="color:#1E9FFF">OPA授权</span>'
                        : '<span>注册列表</span>';
                }},
                {field: 'complianceStatus', title: '合规状态', width: '10%', templet: function(d) {
                    if (d.complianceStatus === 'REGISTERED') {
                        return '<span style="color:green">已注册</span>';
                    } else if (d.complianceStatus === 'DEREGISTERED') {
                        return '<span style="color:red">已注销</span>';
                    }
                    return d.complianceStatus || '-';
                }},
                {field: 'syncTime', title: '同步时间', width: '13%'}
            ]]
            ,done: function () {
                tableMerge.render(this)
            }
        });
    }

    // 搜索按钮
    $('#btnSearchRegistry').click(function() {
        var params = {};
        var sender = $('#searchSender').val();
        var sido = $('#searchSido').val();
        if (sender) params.senderId = sender;
        if (sido) params.sidoName = sido;
        loadSenderRegistry(params);
    });

    // =============================================
    //  4. PA/MSP 列表
    // =============================================
    loadPaList();

    function loadPaList() {
        $.ajax({
            type: 'POST',
            url: globalHost + '/api/v1/admin/sender/ssir/pa/list',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    renderPaListTable(res.data || []);
                }
            },
            error: function() {
                layer.msg('PA列表加载异常', {icon: 2});
            }
        });
    }

    function renderPaListTable(data) {
        table.render({
            elem: '#paListTable'
            ,height: 400
            ,page: true
            ,limit: 30
            ,cellMinWidth: 'auto'
            ,data: data
            ,cols: [[
                {field: 'seq', title: '序号', type: 'numbers', width: '5%'},
                {field: 'erauRef', title: 'ERAU编号', width: '25%'},
                {field: 'pamspOrgName', title: 'PA/MSP组织名', width: '45%'},
                {field: 'syncTime', title: '同步时间', width: '25%'}
            ]]
            ,done: function () {
                tableMerge.render(this)
            }
        });
    }

});
