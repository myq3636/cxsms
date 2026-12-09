/*
 * Shared by monitor-chart-gateway*.html (docs/designs/2026-11-25-gateway-metrics-chart-design.md, Surface;
 * docs/网关监控页面优化.md): the GET of the gw metrics APIs, the chart cards (title and legend in HTML, the chart in
 * between), the collapsible sections, the names of customers and channels.
 */
var GW = (function () {
    var charts = {};
    var clicks = {};    // chart id -> the click handler of its latest render (a chart may change what it shows)
    var names = {};     // ssid -> customer / channel name (from /admin/customer/list)
    // distinct enough side by side; a curve keeps its color by its place in the chart
    var PALETTE = ['#2563eb', '#16a34a', '#f59e0b', '#9333ea', '#0891b2', '#db2777', '#65a30d', '#ea580c', '#4f46e5',
        '#0d9488', '#b45309', '#7c3aed', '#059669', '#e11d48', '#0284c7', '#a16207', '#6d28d9', '#15803d', '#be123c',
        '#1d4ed8', '#c2410c', '#0f766e', '#86198f', '#4d7c0f'];
    var THRESHOLD_COLOR = '#dc2626';

    function get(path, params, ok) {
        var qs = $.param(params || {});
        $.ajax({
            type: 'GET',
            url: globalHost + '/api/v1/admin/' + path + (qs ? '?' + qs : ''),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function (res) {
                if (res.code === 200) {
                    ok(res.data || {});
                } else {
                    layer.msg((res.message || '查询失败') + '（' + path + '）', { icon: 2 });
                }
            },
            error: function () {
                layer.msg('查询失败：' + path, { icon: 2 });
            }
        });
    }

    function loadNames(done) {
        get('customer/list', {}, function (d) {
            $.each((d.customer || []).concat(d.dc || []), function (i, c) {
                names[String(c.ssid)] = c.customerName;
            });
            if (done) done(d);
        });
    }

    function nameOf(ssid) {
        var n = names[String(ssid)];
        return n ? n + '（' + ssid + '）' : String(ssid);
    }

    function esc(s) {
        return String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g, function (c) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
        });
    }

    /* every <div class="gw-card" data-chart="id" [data-height="px"]>: a head (title, units, tools), a note, the chart, the legend */
    function initCards(root) {
        $(root || document).find('.gw-card[data-chart]').each(function () {
            var card = $(this);
            if (card.data('ready')) return;
            card.data('ready', true);
            var id = card.attr('data-chart');
            card.html('<div class="gw-card-head"><div class="gw-card-title"></div><div class="gw-card-tools">'
                + '<a class="gw-lg-all" href="javascript:;">全选</a><a class="gw-lg-none" href="javascript:;">全不选</a>'
                + '<a class="gw-save" href="javascript:;">保存图片</a></div></div>'
                + '<div class="gw-card-sub"></div>'
                + '<div class="gw-chart-box"><div id="' + id + '" class="gw-chart" style="height:' + (card.attr('data-height') || 320) + 'px"></div>'
                + '<div class="gw-empty-note">所选时间内没有数据</div></div>'
                + '<div class="gw-legend"></div>');
            card.find('.gw-lg-all').on('click', function () { selectAll(id, true); });
            card.find('.gw-lg-none').on('click', function () { selectAll(id, false); });
            card.find('.gw-save').on('click', function () {
                var c = charts[id];
                if (!c) return;
                var a = document.createElement('a');
                a.href = c.getDataURL({ type: 'png', pixelRatio: 2, backgroundColor: '#fff' });
                a.download = (card.find('.gw-card-title').text() || id) + '.png';
                document.body.appendChild(a);
                a.click();
                document.body.removeChild(a);
            });
        });
    }

    /* <div class="gw-section" id="..."><div class="gw-section-head">..</div><div class="gw-section-body">..</div></div>:
       a click on the head folds the body; remembered in this browser (localStorage, may be unavailable) */
    function initSections(page) {
        $('.gw-section').each(function () {
            var sec = $(this), key = 'gw.fold.' + page + '.' + sec.attr('id');
            var folded = false;
            try { folded = localStorage.getItem(key) === '1'; } catch (e) { folded = false; }
            sec.toggleClass('gw-folded', folded);
            sec.children('.gw-section-head').on('click', function (ev) {
                if ($(ev.target).closest('.layui-form, a, select, input, .layui-form-select').length) return;
                var now = !sec.hasClass('gw-folded');
                sec.toggleClass('gw-folded', now);
                try { localStorage.setItem(key, now ? '1' : '0'); } catch (e) { /* not kept */ }
                if (!now) {
                    sec.find('.gw-chart').each(function () { if (charts[this.id]) charts[this.id].resize(); });
                }
            });
        });
    }

    function selectAll(id, on) {
        var c = charts[id];
        if (!c) return;
        var o = c.getOption(), sel = {};
        $.each(((o.legend || [])[0] || {}).data || [], function (i, n) { sel[typeof n === 'string' ? n : n.name] = on; });
        c.setOption({ legend: { selected: sel } });
        paintLegend(id);
    }

    function selectedOf(c) {
        var o = c.getOption();
        return ((o.legend || [])[0] || {}).selected || {};
    }

    /* the legend under the chart: a grid of items (columns by width, as many rows as needed), click to show / hide */
    function legend(id, items) {
        var box = $('#' + id).closest('.gw-card').find('.gw-legend');
        box.html($.map(items, function (it) {
            return '<span class="gw-lg-item" data-name="' + esc(it.name) + '" title="' + esc(it.name) + '">'
                + '<i class="gw-lg-mark' + (it.dashed ? ' gw-lg-dashed' : it.dotted ? ' gw-lg-dotted' : '') + '" style="'
                + (it.dashed || it.dotted ? 'border-color:' : 'background:') + it.color + '"></i>'
                + '<span class="gw-lg-text">' + esc(it.name) + '</span></span>';
        }).join(''));
        box.find('.gw-lg-item').on('click', function () {
            var c = charts[id];
            if (!c) return;
            c.dispatchAction({ type: 'legendToggleSelect', name: $(this).attr('data-name') });
            paintLegend(id);
        });
        box.closest('.gw-card').find('.gw-lg-all, .gw-lg-none').toggle(items.length > 3);
        paintLegend(id);
    }

    function paintLegend(id) {
        var c = charts[id];
        if (!c) return;
        var sel = selectedOf(c);
        $('#' + id).closest('.gw-card').find('.gw-legend').find('.gw-lg-item').each(function () {
            $(this).toggleClass('gw-lg-off', sel[$(this).attr('data-name')] === false);
        });
    }

    /* the zoom and the legend the user set on a chart, to keep them when it is refreshed */
    function viewOf(chart) {
        var o = chart.getOption();
        if (!o) return null;
        var z = (o.dataZoom || [])[0] || {};
        return { start: z.start, end: z.end, selected: ((o.legend || [])[0] || {}).selected };
    }

    /* the rate units the page may show per minute: the axis unit -> its per minute name */
    var PER_MINUTE = { 'TPS': '条/分钟', '次/秒': '次/分钟', '条/秒': '条/分钟' };

    function fmtNum(v) {
        if (v === null || v === undefined) return '-';
        return Math.abs(v) >= 100 ? Math.round(v) : Math.round(v * 100) / 100;
    }

    /* d: {title, unit, unit2, timeList, series:[{name,key,yAxis,role,legacy,data}], refLines:[{name,value,yAxis}],
           alerts:[{time,alert,module,metric,value}]}
       opts: title, subtext, keyNames(s), onClick(label, seriesName), bar, stack, noAlerts,
             keep (a refresh of the same query: the zoom and the legend selection stay as the user left them),
             perMinute (the rates of an axis in TPS or 次/秒 shown x 60, per minute) */
    function render(domId, d, opts) {
        opts = opts || {};
        // per minute: the rate axes x 60 (the API gives rates to 4 decimals for this)
        var factor = [1, 1], unit = [d.unit || '', d.unit2 || ''];
        if (opts.perMinute) {
            $.each(unit, function (i, u) {
                if (PER_MINUTE[u]) { factor[i] = 60; unit[i] = PER_MINUTE[u]; }
            });
        }
        d = $.extend({}, d, { unit: unit[0], unit2: d.unit2 ? unit[1] : d.unit2 });
        var el = document.getElementById(domId);
        if (!el) return;
        var card = $(el).closest('.gw-card');
        card.find('.gw-card-title').text(opts.title || d.title || '');
        var unitText = (d.unit ? '单位 ' + d.unit : '') + (d.unit2 ? '，右轴 ' + d.unit2 : '');
        card.find('.gw-card-sub').html(esc(unitText) + (opts.subtext ? (unitText ? ' · ' : '') + esc(opts.subtext) : ''));
        var chart = charts[domId];
        if (!chart) {
            chart = echarts.init(el, 'walden');
            charts[domId] = chart;
            chart.on('click', function (p) {
                if (clicks[domId]) clicks[domId](p.name, p.seriesName);
            });
        }
        clicks[domId] = opts.onClick || null;
        var view = opts.keep ? viewOf(chart) : null;
        var selected = {}, items = [], firstOnAxis = {}, raw = [], units = [], anyValue = false;
        var series = (d.series || []).map(function (s, i) {
            var threshold = s.role === 'threshold';
            // a line of the earlier window (对比昨天 / 上周): the color of its line of now, dotted and lighter
            var compare = s.role === 'compare';
            var name = opts.keyNames && !threshold && !compare ? opts.keyNames(s) : s.name;
            var color = threshold ? THRESHOLD_COLOR : PALETTE[(compare ? s.pair : i) % PALETTE.length];
            var axis = s.yAxis === 1 && d.unit2 ? 1 : 0;
            var f = threshold ? 1 : factor[axis];
            raw.push($.map(s.data || [], function (v) { return [v === null || v === undefined ? null : (f === 1 ? v : Math.round(v * f * 100) / 100)]; }));
            units.push(unit[axis]);
            $.each(s.data || [], function (k, v) { if (v !== null && v !== undefined) anyValue = true; });
            selected[name] = view && view.selected && view.selected[name] !== undefined ? view.selected[name] : !s.legacy;
            items.push({ name: name, color: color, dashed: threshold, dotted: compare });
            var one = {
                name: name, type: opts.bar ? 'bar' : 'line', smooth: !threshold, showSymbol: false, yAxisIndex: axis,
                itemStyle: { color: color },
                lineStyle: { color: color, width: threshold ? 1.5 : 2, type: threshold ? 'dashed' : compare ? 'dotted' : 'solid', opacity: compare ? 0.6 : 1 },
                stack: opts.stack ? 'all' : undefined, areaStyle: opts.stack ? { color: color, opacity: 0.35 } : undefined,
                // a point without a value is drawn as 0; a threshold that is not reported is no line
                data: threshold ? raw[i] : $.map(raw[i], function (v) { return [v === null ? 0 : v]; }),
                z: threshold ? 5 : 2
            };
            if (!threshold && !compare && firstOnAxis[axis] === undefined) firstOnAxis[axis] = i;
            return one;
        });
        $.each(d.refLines || [], function (i, r) {
            var at = firstOnAxis[r.yAxis === 1 && d.unit2 ? 1 : 0];
            if (at === undefined) return;
            var s = series[at];
            s.markLine = s.markLine || { silent: true, symbol: 'none', lineStyle: { color: '#9ca3af', type: 'dashed', width: 1 },
                label: { position: 'end', color: '#6b7280' }, data: [] };
            s.markLine.data.push({ yAxis: r.value, name: r.name, label: { formatter: r.name } });
        });
        if (series.length && d.alerts && d.alerts.length && !opts.noAlerts) {
            var host = series[firstOnAxis[0] !== undefined ? firstOnAxis[0] : 0];
            host.markPoint = {
                symbol: 'pin', symbolSize: 32, itemStyle: { color: THRESHOLD_COLOR },
                data: d.alerts.map(function (a) {
                    return { name: a.alert, coord: [a.time, 0], value: '!', tooltip: { formatter: a.module + ' ' + a.alert + ' ' + a.value } };
                })
            };
        }
        var yAxis = [{ type: 'value', name: d.unit || '', nameTextStyle: { align: 'left' } }];
        if (d.unit2) yAxis.push({ type: 'value', name: d.unit2, nameTextStyle: { align: 'right' }, splitLine: { show: false } });
        chart.setOption({
            animation: false,
            tooltip: {
                trigger: 'axis', confine: true,
                // the largest first with its unit, at most 15 lines (a chart of 30 curves still fits on the screen);
                // a point drawn as 0 that had no data is left out and counted; the thresholds last
                formatter: function (ps) {
                    ps = $.isArray(ps) ? ps : [ps];
                    if (!ps.length) return '';
                    var rows = [], limits = [], none = 0;
                    $.each(ps, function (i, p) {
                        var v = (raw[p.seriesIndex] || [])[p.dataIndex];
                        if (v === null || v === undefined) {
                            if (series[p.seriesIndex] && series[p.seriesIndex].lineStyle.type !== 'dashed') none++;
                            return;
                        }
                        (series[p.seriesIndex].lineStyle.type === 'dashed' ? limits : rows).push({ p: p, v: v });
                    });
                    rows.sort(function (a, b) { return b.v - a.v; });
                    var line = function (r) {
                        return r.p.marker + esc(r.p.seriesName) + '：<b>' + fmtNum(r.v) + '</b> ' + esc(units[r.p.seriesIndex] || '');
                    };
                    var html = esc(ps[0].axisValue) + '<br/>' + $.map(rows.slice(0, 15), line).join('<br/>');
                    var more = rows.slice(15), zeros = $.grep(more, function (r) { return !r.v; }).length;
                    var notes = [];
                    if (more.length) notes.push('另有 ' + more.length + ' 条' + (zeros === more.length ? '（都是 0）' : ''));
                    if (none) notes.push(none + ' 条这个时间点没有数据');
                    if (limits.length) html += '<br/>' + $.map(limits, line).join('<br/>');
                    if (notes.length) html += '<br/><span style="color:#9ca3af">' + notes.join('，') + '</span>';
                    return html;
                }
            },
            legend: { show: false, data: series.map(function (s) { return s.name; }), selected: selected },
            grid: { left: 8, right: 12, top: 30, bottom: 42, containLabel: true },
            xAxis: { type: 'category', boundaryGap: !!opts.bar, data: d.timeList || [] },
            yAxis: yAxis,
            dataZoom: [{ type: 'slider', show: !opts.bar, xAxisIndex: [0], bottom: 6, height: 18,
                start: view && view.start !== undefined ? view.start : 0, end: view && view.end !== undefined ? view.end : 100 }],
            series: series
        }, true);
        legend(domId, items);
        // nothing at all in the period (not even a 0 reported): say so instead of empty axes
        card.toggleClass('gw-empty', !anyValue);
    }

    /* the period of the APIs: a preset (3h ... y), or yyyyMMddHHmm-yyyyMMddHHmm for 自定义 (3h until a range is chosen) */
    function period() {
        var v = $('#period').val();
        if (v !== 'custom') return v;
        var m = /^(\d{4})-(\d\d)-(\d\d) (\d\d):(\d\d) - (\d{4})-(\d\d)-(\d\d) (\d\d):(\d\d)$/.exec($('#range').val() || '');
        return m ? m[1] + m[2] + m[3] + m[4] + m[5] + '-' + m[6] + m[7] + m[8] + m[9] + m[10] : '3h';
    }

    function isCustom() {
        return $('#period').val() === 'custom';
    }

    /* 周期 自定义 shows the range input (#range, a laydate of two times); a chosen range calls changed() */
    function initPeriod(changed) {
        layui.use(['laydate'], function () {
            layui.laydate.render({
                elem: '#range', type: 'datetime', format: 'yyyy-MM-dd HH:mm', range: ' - ', max: 0, trigger: 'click',
                done: function (value) {
                    $('#range').val(value);
                    if (value) changed();
                }
            });
        });
    }

    function showCustom() {
        $('.gw-custom').toggle(isCustom());
    }

    /* another page of Portal in its own tab, as its menu item opens it; a new window where there is no menu (the preview) */
    function openPage(url, title) {
        try {
            var p = window.parent;
            if (p && p !== window && p.$) {
                var li = p.$('.left-nav #nav li').filter(function () { return p.$(this).children('a').attr('_href') === url; });
                if (li.length) {
                    li.first().trigger('click');
                    return;
                }
            }
        } catch (e) {
            // another origin: open it apart
        }
        window.open(url, '_blank');
    }

    /* yy-MM-dd HH:mm (the axis) -> yyyyMMddHHmm (the detail API) */
    function toTime(label) {
        var m = /^(\d\d)-(\d\d)-(\d\d)(?: (\d\d))?(?::(\d\d))?$/.exec(label || '');
        if (!m) return '';
        return '20' + m[1] + m[2] + m[3] + (m[4] || '') + (m[5] || '');
    }

    function fmtTime(ms) {
        if (!ms) return '-';
        var d = new Date(ms), p = function (n) { return (n < 10 ? '0' : '') + n; };
        return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) + ' ' + p(d.getHours()) + ':' + p(d.getMinutes()) + ':' + p(d.getSeconds());
    }

    $(window).on('resize', function () {
        $.each(charts, function (k, c) { c.resize(); });
    });

    return { get: get, render: render, loadNames: loadNames, nameOf: nameOf, toTime: toTime, fmtTime: fmtTime, esc: esc,
        initCards: initCards, initSections: initSections, openPage: openPage, period: period, isCustom: isCustom,
        initPeriod: initPeriod, showCustom: showCustom };
})();
