/* the drill-down of a point of a system panel: its curves by module at that time (a table and bars) */
layui.use(['layer'], function () {
    GW.initCards();
    var q = {};
    try {
        q = JSON.parse(localStorage.getItem('gw_detail') || '{}');
    } catch (e) {
        q = {};
    }
    if (!q.panel || !q.time) {
        $('#d-body').html('<tr><td>没有选中的时间点</td></tr>');
        return;
    }
    GW.get('chart/gwMetrics/detail', { panel: q.panel, time: q.time, period: q.period, stat: q.stat }, function (d) {
        var cols = d.columns || [], rows = d.rows || [];
        $('#d-head').html('<tr><th>模块</th>' + $.map(cols, function (c) { return '<th>' + c + '</th>'; }).join('') + '</tr>');
        $('#d-body').html($.map(rows, function (r) {
            return '<tr><td>' + GW.esc(r.module) + '</td>' + $.map(cols, function (c) {
                return '<td>' + (r[c] === undefined ? '-' : r[c]) + '</td>';
            }).join('') + '</tr>';
        }).join('') || '<tr><td colspan="' + (cols.length + 1) + '">这个时间点没有数据</td></tr>');
        GW.render('p-detail', {
            title: d.title, unit: d.unit,
            timeList: $.map(rows, function (r) { return r.module; }),
            series: $.map(cols, function (c) {
                return [{ name: c, data: $.map(rows, function (r) { return r[c] === undefined ? null : r[c]; }) }];
            })
        }, { bar: true, title: d.title + '（' + d.time + '，按模块）', noAlerts: true });
    });
});
