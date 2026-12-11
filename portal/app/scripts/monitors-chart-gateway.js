/* 网关性能监控 (monitor-chart-gateway.html): the key numbers, machines and modules, the system panels by section, the alerts */
layui.use(['form', 'layer'], function () {
    var form = layui.form;
    var PANELS = ['throughput', 'failure', 'e2e', 'flow', 'drCustomer', 'drChannel', 'backlog', 'pending', 'lag', 'consumer', 'vendorRtt', 'vendorDr',
        'redisOp', 'dbOp', 'jvm', 'gc', 'resource', 'host', 'redisMem'];
    var BY_CHANNEL = { vendorRtt: true, vendorDr: true };
    // the machines' panels: every host, the module filters do not apply
    var HOST_PANELS = { host: true, redisMem: true };
    // the panels 对比 adds the earlier window to (业务流量): the others would double tens of lines
    var COMPARE_PANELS = { throughput: true, failure: true, e2e: true, flow: true, drCustomer: true, drChannel: true };
    // a customer chosen in 业务流量: these charts show its counts by ssid (the customer panels of 客户/通道监控)
    var CUSTOMER_PANELS = { throughput: 'funnel', failure: 'ratio', flow: 'dr', drCustomer: 'drResult' };
    var STATUS = { ok: '正常', late: '延迟', offline: '离线', agent_lost: '采集中断' };
    var SERVER = /^(multismppserver|sslsmppserver|commonhttpserver|peeringtcp2server)/, CLIENT = /^(multismppclient|commonhttpclient)/;
    var timer = null;
    // lazy loading: a chart is asked for when its card is on the screen; one off the screen is marked and asked for
    // when it comes (with the keep of all the loads it missed: a filter change in between draws it afresh)
    var onScreen = {}, missed = {}, observer = null;

    function filters() {
        return {
            moduleType: $('#moduleType').val(),
            module: $('#module').val(),
            period: GW.period(),
            stat: $('#stat').val()
        };
    }

    /* 条/分钟: the rate charts and columns per minute (low traffic reads better than 0.02/s) */
    function perMinute() {
        return $('#rate').val() === 'min';
    }

    function openDetail(panel, label) {
        var f = filters();
        localStorage.setItem('gw_detail', JSON.stringify({ panel: panel, time: GW.toTime(label), label: label, period: f.period, stat: f.stat }));
        layer.open({
            title: '按模块查看：' + label, type: 2, shade: 0.2, maxmin: true, shadeClose: true,
            area: ['80%', '80%'], content: '../html/monitor-chart-gateway-sub.html'
        });
    }

    /* keep: an automatic refresh, the charts keep their zoom and legend selection */
    function loadPanel(panel, keep) {
        if (observer && !onScreen[panel]) {
            missed[panel] = missed[panel] === undefined ? keep : missed[panel] && keep;
            return;
        }
        delete missed[panel];
        var p = filters(), days = $('#compare').val(), ossid = $('#ossid').val();
        var path = 'chart/gwMetrics/series', subtext = null;
        p.panel = panel;
        if (BY_CHANNEL[panel]) p.rssid = $('#rssid').val();
        if (ossid && CUSTOMER_PANELS[panel]) {
            path = 'chart/gwSsid/series';
            p = { view: 'customer', panel: CUSTOMER_PANELS[panel], ssid: ossid, period: p.period, unit: 'tps' };
            subtext = GW.nameOf(ossid) + '，按客户的计数，5 分钟一个点，不受模块筛选影响';
        } else if (ossid && COMPARE_PANELS[panel]) {
            subtext = '不分客户：网关没有按客户的耗时，这里仍是系统合计';
        }
        var draw = function (d) {
            GW.render('p-' + panel, d, {
                keyNames: BY_CHANNEL[panel] ? function (s) { return GW.nameOf(s.key); } : null,
                // the drill-down is by module: not for a customer's counts
                onClick: path === 'chart/gwSsid/series' ? null : function (label) { openDetail(panel, label); },
                keep: keep,
                perMinute: perMinute(),
                subtext: subtext !== null ? subtext : HOST_PANELS[panel] ? '所有机器'
                    : d.unit === 'ms' && panel !== 'gc' ? '多个模块合并时取各模块 ' + p.stat + ' 的最大值' : ''
            });
        };
        GW.get(path, p, function (d) {
            if (!days || !COMPARE_PANELS[panel]) {
                draw(d);
                return;
            }
            // the same window days earlier (period~{n}d), point by point under the lines of now
            var q = $.extend({}, p, { period: p.period + '~' + days + 'd' });
            GW.get(path, q, function (e) {
                var tag = days === '1' ? '昨天' : '上周';
                var now = $.grep(d.series || [], function (s) { return s.role !== 'threshold'; });
                var earlier = [];
                $.each(e.series || [], function (i, s) {
                    if (s.role === 'threshold') return;
                    var pair = -1;
                    $.each(now, function (k, t) { if (t.name === s.name) pair = k; });
                    earlier.push($.extend({}, s, { name: tag + '·' + s.name, role: 'compare', pair: pair < 0 ? i : pair }));
                });
                draw($.extend({}, d, { series: (d.series || []).concat(earlier) }));
            });
        });
    }

    function pct(x) {
        return x === null || x === undefined ? '-' : x + '%';
    }

    /* a bar of a percentage: green, amber from 75, red from 90 */
    function meter(label, v, extra) {
        var w = v === null || v === undefined ? 0 : Math.max(0, Math.min(100, v));
        return '<div class="gw-meter"><span>' + label + '</span><div class="gw-meter-bar"><i class="' + (w >= 90 ? 'gw-bad' : w >= 75 ? 'gw-warn' : '')
            + '" style="width:' + w + '%"></i></div><b>' + pct(v) + (extra || '') + '</b></div>';
    }

    function hostCard(a) {
        var badge = a.never ? '<span class="gw-badge gw-badge-never">未接入</span>'
            : a.lost ? '<span class="gw-badge gw-badge-lost">采集中断</span>'
            : a.retrying ? '<span class="gw-badge gw-badge-retry">重试中</span>'
            : '<span class="gw-badge gw-badge-ok">采集中</span>';
        var html = '<div class="gw-host"><span class="gw-host-name">' + GW.esc(a.host) + '</span>' + badge;
        if (a.never) {
            return html + '<div class="gw-host-foot">配置了这台机器，但从没收到过它的数据：没有部署采集程序，或者连不上 Portal、密钥不对</div></div>';
        }
        var s = a.stats || {};
        html += meter('CPU', s.cpuPct) + meter('内存', s.memPct)
            + meter('磁盘', s.diskPct, s.disk ? ' ' + GW.esc(s.disk) : '');
        return html + '<div class="gw-host-foot">最后心跳 ' + GW.fmtTime(a.lastSeen)
            + (s.load !== undefined ? '，负载 ' + s.load : '')
            + (a.lagBytes > 0 ? '，未读 ' + a.lagBytes + ' 字节' : '')
            + (a.retrying ? '<br/>' + GW.esc(a.lastError || '') : '') + '</div></div>';
    }

    var alertCount = null;

    /* the key numbers: the modules' latest whole minute added up (the alerts: of the chosen period) */
    function kpis(modules) {
        var min = perMinute(), sum = function (test, k) {
            var t = null;
            $.each(modules, function (i, m) {
                var v = m[min ? k.replace('Tps', 'Min') : k];
                if (test(m.module) && v !== null && v !== undefined) t = (t || 0) + v;
            });
            return t === null ? '-' : Math.round(t * 100) / 100;
        };
        var any = function () { return true; };
        var e2e = null, bad = 0, backlog = null;
        $.each(modules, function (i, m) {
            if (m.e2eP95 !== null && m.e2eP95 !== undefined) e2e = Math.max(e2e || 0, m.e2eP95);
            if (m.backlog !== null && m.backlog !== undefined) backlog = (backlog || 0) + m.backlog;
            if (m.status !== 'ok') bad++;
        });
        var rate = min ? '条/分钟' : '条/秒';
        var items = [
            ['客户提交 MT', sum(function (n) { return SERVER.test(n); }, 'inTps'), rate],
            ['发给供应商', sum(any, 'outTps'), rate],
            ['供应商回 DR', sum(function (n) { return CLIENT.test(n); }, 'inTps'), rate],
            ['发给客户 DR', sum(any, 'drTps'), rate],
            ['Stream 积压', backlog === null ? '-' : Math.round(backlog), '条'],
            ['MT 端到端 p95', e2e === null ? '-' : Math.round(e2e), 'ms'],
            ['不正常的模块', bad, '个', bad > 0],
            ['告警（所选时间）', alertCount === null ? '-' : alertCount, '条', alertCount > 0]
        ];
        $('#gw-kpis').html($.map(items, function (it) {
            return '<div class="gw-kpi' + (it[3] ? ' gw-kpi-bad' : '') + '"><div class="gw-kpi-name">' + it[0] + '</div><div class="gw-kpi-value">'
                + it[1] + '<small>' + it[2] + '</small></div></div>';
        }).join(''));
    }

    var lastModules = [];

    function loadOverview() {
        GW.get('chart/gwMetrics/overview', {}, function (d) {
            var html = '', min = perMinute();
            lastModules = d.modules || [];
            kpis(lastModules);
            $('.gw-rate-h').each(function () { $(this).text($(this).attr('data-name') + (min ? '/分钟' : '/s')); });
            $.each(d.modules || [], function (i, m) {
                var idle = m.idle || [];
                // "-": the column does not apply or there is no data; "无样本": it applies, nothing to measure this minute
                var v = function (x, k) {
                    if (x !== null && x !== undefined) return x;
                    return idle.indexOf(k) >= 0 ? '<span class="gw-idle">无样本</span>' : '-';
                };
                html += '<tr><td>' + GW.esc(m.label || m.module) + '</td><td>' + GW.esc(m.host || '-') + '</td><td class="gw-status-' + m.status + '">'
                    + (STATUS[m.status] || m.status) + '</td><td>' + v(min ? m.inMin : m.inTps) + '</td><td>' + v(min ? m.outMin : m.outTps)
                    + '</td><td>' + v(min ? m.drMin : m.drTps)
                    + '</td><td>' + v(m.backlog) + '</td><td>' + v(m.lagP95, 'lagP95') + '</td><td>' + v(m.rttP95, 'rttP95')
                    + '</td><td>' + v(m.e2eP95, 'e2eP95')
                    + '</td><td>' + GW.fmtTime(m.lastTime) + '（' + m.ageSec + ' 秒前）</td></tr>';
            });
            $('#gw-overview').html(html || '<tr><td colspan="11">最近一天没有数据（采集程序没有推送，或 gw.metrics.agents 没有配置这台机器）</td></tr>');
            var hosts = $.map(d.agents || [], hostCard);
            $('#gw-hosts').html(hosts.length ? hosts.join('') : '<div class="gw-note">还没有采集程序推送过数据</div>');
        });
    }

    function loadAlerts() {
        var f = filters();
        GW.get('chart/gwMetrics/alerts', { period: f.period, moduleType: f.moduleType, module: f.module }, function (d) {
            var html = '';
            alertCount = (d.alerts || []).length;
            kpis(lastModules);
            $.each(d.alerts || [], function (i, a) {
                html += '<tr><td>' + GW.fmtTime(a.ts) + '</td><td>' + GW.esc(a.module) + '</td><td>' + GW.esc(a.alert) + '</td><td>' + GW.esc(a.metric)
                    + '</td><td>' + a.value + '</td><td>' + a.threshold + '</td><td>' + GW.esc(a.host) + '</td></tr>';
            });
            $('#gw-alerts').html(html || '<tr><td colspan="7">所选时间内没有告警</td></tr>');
        });
    }

    function loadModules() {
        GW.get('chart/gwMetrics/modules', {}, function (d) {
            var type = $('#moduleType').val(), cur = $('#module').val(), labels = d.labels || {};
            var list = type ? ((d.types || {})[type] || []) : (d.modules || []);
            $('#module').html('<option value="">全部</option>' + $.map(list, function (m) {
                return '<option value="' + GW.esc(m) + '"' + (m === cur ? ' selected' : '') + '>' + GW.esc(labels[m] || m) + '</option>';
            }).join(''));
            form.render('select');
        });
    }

    function loadCustomers() {
        GW.get('chart/gwSsid/ssids', { view: 'customer' }, function (d) {
            var cur = $('#ossid').val();
            $('#ossid').html('<option value="">全部（系统合计）</option>' + $.map(d.ssids || [], function (s) {
                return '<option value="' + s + '"' + (String(s) === cur ? ' selected' : '') + '>' + GW.esc(GW.nameOf(s)) + '</option>';
            }).join(''));
            form.render('select');
        });
    }

    function loadChannels() {
        GW.get('chart/gwSsid/ssids', { view: 'channel' }, function (d) {
            $('#rssid').html('<option value="">前10个</option>' + $.map(d.ssids || [], function (s) {
                return '<option value="' + s + '">' + GW.esc(GW.nameOf(s)) + '</option>';
            }).join(''));
            form.render('select');
        });
    }

    function loadAll(keep) {
        loadOverview();
        $.each(PANELS, function (i, p) { loadPanel(p, keep === true); });
        loadAlerts();
    }

    /* every 30 s for the last 3 or 6 hours; a custom time stays as it is */
    function schedule() {
        if (timer) clearInterval(timer);
        var period = $('#period').val();
        if ($('#auto').prop('checked') && (period === '3h' || period === '6h')) {
            timer = setInterval(function () { loadAll(true); }, 30000);
        }
    }

    function watchCards() {
        if (!window.IntersectionObserver) return;   // an old browser: every chart at once, as before
        observer = new IntersectionObserver(function (entries) {
            $.each(entries, function (i, e) {
                var panel = $(e.target).attr('data-chart').replace(/^p-/, '');
                onScreen[panel] = e.isIntersecting;
                if (e.isIntersecting && missed[panel] !== undefined) loadPanel(panel, missed[panel]);
            });
        }, { rootMargin: '300px 0px' });
        $('.gw-card[data-chart^="p-"]').each(function () { observer.observe(this); });
    }

    form.on('select(filter)', function (data) {
        if (data.elem.id === 'moduleType') loadModules();
        if (data.elem.id === 'period') {
            GW.showCustom();
            if (GW.isCustom() && !$('#range').val()) {
                $('#range').trigger('click');   // choose the range first; it loads when chosen
                schedule();
                return;
            }
        }
        loadAll();
        schedule();
    });
    form.on('select(ossid)', function () {
        $.each(COMPARE_PANELS, function (panel) { loadPanel(panel); });
    });
    $('#to-ssid').on('click', function () {
        // the customer page picks it up when it opens (it may already be open: it then keeps its own choice)
        try { localStorage.setItem('gw_pick_customer', $('#ossid').val() || ''); } catch (e) { /* not passed */ }
        GW.openPage('../html/monitor-chart-gateway-ssid.html', '客户/通道监控');
    });
    form.on('select(rssid)', function () {
        loadPanel('vendorRtt');
        loadPanel('vendorDr');
    });
    form.on('checkbox(auto)', schedule);
    $('#to-cdr').on('click', function () { GW.openPage('../html/monitor-chart-base.html', '监控消息图表'); });

    GW.initCards();
    GW.initSections('gateway');
    GW.initPeriod(function () { loadAll(); schedule(); });
    watchCards();
    GW.loadNames(function () { loadChannels(); loadCustomers(); loadAll(); });
    loadModules();
    form.render();
    schedule();
});
