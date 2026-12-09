layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['laydate', 'formSelects', 'laypage', 'form', 'table'], function() {
    var laydate = layui.laydate;
    var laypage = layui.laypage;
    var formSelects = layui.formSelects;
    var form = layui.form;
    var table = layui.table;
    var searchParams = {}; 

	var myItem = echarts.init(document.getElementById('item'));
	var myAxis = echarts.init(document.getElementById('axis'));
	var colors = ['#c1232b', '#B5C334', '#FCCE10', '#FCCE10', '#27727B']
	var itemOption = {
		title: {
			text: '运营商发送消息数',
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
				restore: { show: true },
				saveAsImage: { show: true }
			},
			x: 'left'
		},
		calculable: true,
		series: [{
			name: '运营商发送消息数',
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
			text: '运营商发送成功率',
			subtext: '柱状图'
		},
		tooltip: {
			trigger: 'item'
		},
		toolbox: {
			show: true,
			feature: {
				dataView: { show: true, readOnly: false },
				restore: { show: true },
				saveAsImage: { show: true }
			}
		},
		calculable: true,
		grid: {
			borderWidth: 0,
			top: 140,
			y: 80,
			y2: 60
		},
		xAxis: [{
			type: 'category',
			show: true,
			data: []
		}],
		yAxis: [{
			type: 'value',
			show: true
		}],
		series: [{
			name: '运营商发送成功率',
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
						formatter: '{b}：{c}%'
					}
				}
			},
			data: []
		}]
	};	
	
    laydate.render({
        elem: '#start',
		min: -2,
		max: 0,
        done: function(value) {
            searchParams.startTime = value;
        }
    });
    laydate.render({
        elem: '#end',
		min: -2,
		max: 0,
        done: function(value) {
            searchParams.endTime = value;
        }
    });

    form.on('submit(search)', function(data) {
        searchParams = data.field;       
        getCdrs();
        return false;
    });
	
	getCdrs();
	
	function getCdrs() {
        var url = globalHost +'/api/v1/admin/sms/opList?';
        if (searchParams.startTime && searchParams.endTime) {
            url += 'startTime=' + (new Date(searchParams.startTime).valueOf()).toString() + '&endTime=' + (new Date(searchParams.endTime).valueOf()).toString();                                             
        }
		
		itemOption.series[0].data = [];
		option.xAxis[0].data = [];
		option.series[0].data = [];
		//$('.total-list').empty();

		$.ajax({
			type: 'GET',
			url: url,
			dataType: 'json',
			headers: {
				'Content-Type': 'application/json;charset=utf-8',
				'Authorization': localStorage.getItem('token')
			},
			success: function(res) {
				console.log('fffffff', res);
				if (res.code === 200) {
					var lis = '';
					for (var i = 0; i < res.data.length; i++) {
						itemOption.series[0].data.push({ value: res.data[i].totalMsgNumber, name: res.data[i].operator });									   
					}
					for (var i = 0; i < res.data.length; i++) {
						option.xAxis[0].data.push(res.data[i].operator);
						option.series[0].data.push(res.data[i].successfulRate);
						lis += '<li><span style="background-color:' + colors[i] + ';"></span><b style="font-weight: normal;">' + res.data[i].operator + '：' + res.data[i].successfulRate + '次</b></li>'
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
})

// 基于准备好的dom，初始化echarts实例

// 指定图表的配置项和数据


// 使用刚指定的配置项和数据显示图表。