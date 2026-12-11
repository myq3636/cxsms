/* 客户/通道监控 (monitor-chart-gateway-ssid.html): the counts by ssid of the gateway; the rankings pick the one the details show */
layui.use(['form', 'layer'], function () {
    var form = layui.form;
    var VIEWS = {
        customer: { label: '客户', panels: ['funnel', 'ratio', 'dr', 'drWindow', 'drResult'], prefix: 'c-',
            tops: [{ id: 'c-top', stage: 'insubmit', action: 'received', title: '提交量最多的客户', stack: true },
                   { id: 'c-topRejected', stage: 'insubmit', action: 'rejected_before_redis', title: '被拒最多的客户', bar: true }] },
        channel: { label: '通道', panels: ['funnel', 'flow', 'drReturn', 'drResult'], prefix: 'h-',
            tops: [{ id: 'h-top', stage: 'outsubmit', action: 'smpp_sent,http_sent', title: '发送量最多的通道', stack: true },
                   { id: 'h-topFailed', stage: 'outsubmit', action: 'failed_before_response,window_full', title: '发送失败和窗口满最多的通道', bar: true }] }
    };

    function f() {
        return { view: $('#view').val(), ssid: $('#ssid').val(), period: GW.period(), unit: $('#unit').val(), n: $('#topn').val() };
    }

    function loadSsids(done) {
        var p = f();
        GW.get('chart/gwSsid/ssids', { view: p.view }, function (d) {
            $('#ssid').html('<option value="">全部' + VIEWS[p.view].label + '</option>' + $.map(d.ssids || [], function (s) {
                return '<option value="' + s + '">' + GW.esc(GW.nameOf(s)) + '</option>';
            }).join(''));
            form.render('select');
            if (done) done(d.ssids || []);
        });
    }

    /* a customer passed by 网关性能监控 (更多客户图表), once */
    function passedCustomer() {
        var v = '';
        try {
            v = localStorage.getItem('gw_pick_customer') || '';
            localStorage.removeItem('gw_pick_customer');
        } catch (e) {
            v = '';
        }
        return v;
    }

    function pick(ssid) {
        $('#ssid').val(String(ssid));
        form.render('select');
        loadAll();
    }

    /* the tag of what the details show, with a way back to all */
    function current() {
        var p = f(), v = VIEWS[p.view];
        $('#gw-current').html(p.ssid ? '当前：' + GW.esc(GW.nameOf(p.ssid)) + '<a href="javascript:;" title="看全部' + v.label + '">✕ 看全部</a>'
            : '当前：全部' + v.label);
        $('#gw-current a').on('click', function () { pick(''); });
    }

    /* the DR results of the period, a row per customer / channel (docs/DR结果监控设计.md); sorted by a column, a row picks it */
    var DR_COLUMNS = {
        customer: [['ssid', '客户'], ['expected', '应回'], ['success', '成功'], ['fail', '失败'], ['none', '没有'], ['expiry', '其中过期补发'],
            ['giveUp', '其中送达失败'], ['successRate', '成功率%'], ['noRequest', '没要DR']],
        channel: [['ssid', '通道'], ['expected', '应回'], ['success', '成功'], ['fail', '失败'], ['none', '没回'], ['late', '到期后才回'],
            ['successRate', '成功率%'], ['returnRate', '回收率%']]
    };
    var drData = { rows: [] }, drSort = { key: 'none', desc: true };

    function drCell(row, key) {
        var v = row[key];
        if (key === 'ssid') return GW.esc(GW.nameOf(v));
        if (v === null || v === undefined) return '—';
        return GW.esc(v);
    }

    function renderDr() {
        var view = $('#view').val(), cols = DR_COLUMNS[view], rows = (drData.rows || []).slice();
        rows.sort(function (a, b) {
            var x = a[drSort.key], y = b[drSort.key];
            if (drSort.key === 'ssid') { x = GW.nameOf(x); y = GW.nameOf(y); }
            if (x === null || x === undefined) return 1;
            if (y === null || y === undefined) return -1;
            var c = typeof x === 'string' ? x.localeCompare(y) : x - y;
            return drSort.desc ? -c : c;
        });
        var h = '<thead><tr>' + $.map(cols, function (c) {
            return '<th data-key="' + c[0] + '">' + c[1] + (drSort.key === c[0] ? (drSort.desc ? ' ▼' : ' ▲') : '') + '</th>';
        }).join('') + '</tr></thead><tbody>';
        h += rows.length ? $.map(rows, function (r) {
            return '<tr class="gw-dr-row" data-ssid="' + r.ssid + '">' + $.map(cols, function (c) {
                return '<td' + (c[0] === 'none' && r.none > 0 ? ' class="gw-bad"' : '') + '>' + drCell(r, c[0]) + '</td>';
            }).join('') + '</tr>';
        }).join('') : '<tr><td colspan="' + cols.length + '" style="text-align:center">所选时间内没有数据（网关 Metrics.DrResult.Ssid.Enable 打开、升级到带 DR 结果计数的版本后才有）</td></tr>';
        $('#dr-table').html(h + '</tbody>');
        $('#dr-table th').on('click', function () {
            var k = $(this).attr('data-key');
            drSort = { key: k, desc: drSort.key === k ? !drSort.desc : k !== 'ssid' };
            renderDr();
        });
        $('#dr-table tr.gw-dr-row').on('click', function () { pick($(this).attr('data-ssid')); });
    }

    function loadDr() {
        var p = f();
        $('#dr-title').text(VIEWS[p.view].label + 'DR结果');
        $('#dr-note').text(p.view === 'channel'
            ? '所选时间内每个通道回的 DR：成功、失败、没回（到期时没回、之后也没来）。“没回”到期才确定（一两天），看一天、一周比较准。点表头排序，点一行在下面看它的明细'
            : '所选时间内每个客户收到的 DR：成功（含假 DR）、失败、没有（过期补发 + 送达失败），以及没要 DR 的。点表头排序，点一行在下面看它的明细');
        GW.get('chart/gwSsid/drTable', { view: p.view, period: p.period }, function (d) {
            drData = d;
            renderDr();
        });
    }

    function loadAll() {
        var p = f(), v = VIEWS[p.view];
        loadDr();
        var who = p.ssid ? GW.nameOf(p.ssid) : '全部' + v.label;
        current();
        $.each(v.panels, function (i, panel) {
            var q = { view: p.view, panel: panel, period: p.period, unit: p.unit };
            if (p.ssid) q.ssid = p.ssid;
            GW.get('chart/gwSsid/series', q, function (d) {
                GW.render(v.prefix + panel, d, { title: d.title, subtext: who, noAlerts: true });
            });
        });
        $.each(v.tops, function (i, t) {
            GW.get('chart/gwSsid/top', { view: p.view, stage: t.stage, action: t.action, period: p.period, n: p.n, unit: p.unit }, function (d) {
                GW.render(t.id, d, {
                    title: t.title, stack: t.stack, bar: t.bar, noAlerts: true,
                    keyNames: function (s) { return GW.nameOf(s.key); },
                    onClick: function (label, seriesName) {
                        var m = /（(\d+)）$/.exec(seriesName || '') || /^(\d+)$/.exec(seriesName || '');
                        if (m) pick(m[1]);
                    }
                });
            });
        });
        if (p.view === 'channel') {
            // the channel's response time: the system metric of that channel
            GW.get('chart/gwMetrics/series', { panel: 'vendorRtt', period: p.period, rssid: p.ssid, stat: 'p95' }, function (d) {
                GW.render('h-rtt', d, { title: '供应商响应 p95', subtext: who, keyNames: function (s) { return GW.nameOf(s.key); }, noAlerts: true });
            });
        }
    }

    function setView(v) {
        $('#view').val(v);
        $('.gw-tabs a').each(function () { $(this).toggleClass('gw-on', $(this).attr('data-view') === v); });
        $('#ssid-label').text(VIEWS[v].label);
        $('#top-title').text(VIEWS[v].label + '排行');
        $('.view-customer').toggle(v === 'customer');
        $('.view-channel').toggle(v === 'channel');
        $(window).trigger('resize');   // the charts shown again take their width
        $('#ssid').val('');
        loadSsids();
        loadAll();
    }

    $('.gw-tabs a').on('click', function () {
        var v = $(this).attr('data-view');
        if (v !== $('#view').val()) setView(v);
    });
    form.on('select(filter)', function (data) {
        if (data.elem.id === 'period') {
            GW.showCustom();
            if (GW.isCustom() && !$('#range').val()) {
                $('#range').trigger('click');   // choose the range first; it loads when chosen
                return;
            }
        }
        loadAll();
    });
    $('#to-cdr').on('click', function () { GW.openPage('../html/monitor-chart-base.html', '监控消息图表'); });

    GW.initCards();
    GW.initSections('ssid');
    GW.initPeriod(loadAll);
    // already open in its tab: the storage event of the other page tells it
    window.addEventListener('storage', function (e) {
        if (e.key !== 'gw_pick_customer' || !e.newValue) return;
        var v = passedCustomer();
        if ($('#view').val() !== 'customer') {
            $('#view').val('customer');
            $('.gw-tabs a').each(function () { $(this).toggleClass('gw-on', $(this).attr('data-view') === 'customer'); });
            $('#ssid-label').text(VIEWS.customer.label);
            $('#top-title').text(VIEWS.customer.label + '排行');
            $('.view-customer').show();
            $('.view-channel').hide();
            $(window).trigger('resize');
        }
        loadSsids(function () {
            $('#ssid').val(v);
            form.render('select');
            loadAll();
        });
    });

    var passed = passedCustomer();
    GW.loadNames(function () {
        loadSsids(function (ssids) {
            if (passed && $.inArray(Number(passed), ssids) >= 0) {
                $('#ssid').val(passed);
                form.render('select');
            }
            loadAll();
        });
    });
    form.render();
});
