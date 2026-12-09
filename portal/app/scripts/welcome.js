$(function() {
    window.onload = function() {
var myItem = echarts.init(document.getElementById('item'));
var myAxis = echarts.init(document.getElementById('axis'));
var colors = ['#c1232b', '#B5C334', '#FCCE10', '#FCCE10', '#27727B']
var itemOption = {
    title: {
        text: '短信状态占比',
        subtext: '饼状图',
        x: 'center'
    },
    tooltip: {
        trigger: 'item',
        formatter: '{a} <br/>{b} : {c} ({d}%)'
    },
    toolbox: {
        show: true,
        feature: {
            mark: { show: true },
            dataView: { show: true, readOnly: false },
            magicType: {
                show: true,
                type: ['pie', 'funnel'],
                option: {
                    funnel: {
                        x: '25%',
                        width: '50%',
                        funnelAlign: 'left',
                        max: 1548
                    }
                }
            },
            saveAsImage: { show: true }
        },
        x: 'left'
    },
    calculable: true,
    series: [{
        name: '短信状态占比',
        type: 'pie',
        radius: '55%',
        center: ['50%', '60%'],
        data: [

        ]
    }]
};
var option = {
    title: {
        x: 'center',
        text: '短信消息类型统计',
        subtext: '柱状图'
    },
    tooltip: {
        trigger: 'item'
    },
    toolbox: {
        show: true,
        feature: {
            dataView: { show: true, readOnly: false },
            saveAsImage: { show: true }
        }
    },
    calculable: true,
    grid: {
        top: 170,
        borderWidth: 0,
        y: 80,
        y2: 60
    },
    xAxis: [{
        type: 'category',
        show: true,
        data: []
    }],
    yAxis:{},
    series: [{
        name: '短信消息类型统计',
        type: 'bar',
        itemStyle: {
            normal: {
                color: function(params) {
                    // build a color map as your need.
                    var colorList = [
                        '#C1232B', '#B5C334', '#FCCE10', '#E87C25', '#27727B'
                    ];
                    return colorList[params.dataIndex]
                },
                label: {
                    show: true,
                    position: 'top',
                    formatter: '{b}\n{c}'
                }
            }
        },
        data: []
    }]
};
var time;
        $('#nav li', parent.document).click(function() {
            init();
            if (time) {
                window.clearInterval(time);
            }
            time = window.setInterval(init, 120000);
        })
        $('.layui-tab-title > li', parent.document).click(function() {
            init();
            if (time) {
                window.clearInterval(time);
            }
            time = window.setInterval(init, 120000);
        })
        init();
        time = window.setInterval(init, 120000);

//去掉定时器的方法  


        function init() {
            var ifms = $('.layui-tab-title', parent.document).children();
            console.log(111111111, ifms)

            if (ifms[0].className !== 'layui-this' && time) {
                window.clearInterval(time);
                return;
            }
            itemOption.series[0].data = [];
            option.xAxis[0].data = [];
            option.series[0].data = [];
            $('.total-list').empty();

$.ajax({
    type: 'GET',
    url: globalHost +'/api/v1/admin/app/clickinfo',
    dataType: 'json',
    headers: {
        'Content-Type': 'application/json;charset=utf-8',
        'Authorization': localStorage.getItem('token')
    },
    success: function(res) {
        console.log('fffffff', res);
        if (res.code === 200) {
            var lis = '';
            for (var i = 0; i < res.data.cdrStatus.length; i++) {
                itemOption.series[0].data.push({ value: res.data.cdrStatus[i].codeCount, name: res.data.cdrStatus[i].cdrCode });
                               
            }
			for (var i = 0; i < res.data.cdrType.length; i++) {
				option.xAxis[0].data.push(res.data.cdrType[i].cdrType);
                option.series[0].data.push(res.data.cdrType[i].typeCount);
                lis += '<li><span style="background-color:' + colors[i] + ';"></span><b style="font-weight: normal;">' + res.data.cdrType[i].cdrType + '：' + res.data.cdrType[i].typeCount + '次</b></li>'
            }
            // 使用刚指定的配置项和数据显示图表。
            myItem.setOption(itemOption);
            myAxis.setOption(option);
            //$('.total-list').append(lis);

        } else {
            layer.msg(res.message, {
                icon: 2
            });
        }
    },
    error: function(err) {
        layer.msg('请求失败！', {
            icon: 1
        });
    }
})
}

}
});

// 基于准备好的dom，初始化echarts实例

// 指定图表的配置项和数据


// 使用刚指定的配置项和数据显示图表。