layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['laydate', 'formSelects', 'laypage', 'form'], function() {
    var laydate = layui.laydate;
    var laypage = layui.laypage;
    var formSelects = layui.formSelects;
    var form = layui.form;
    var searchParams = {};
    var currentPageParams = {};
    var records;
	var selectCustomer;

	getMonitor(records);
	getMonitorLogging(records);
	form.on('submit(search)', function(data) {
		console.log(data.field);
        searchParams = data.field;
        getMonitor(searchParams);
        getMonitorLogging(searchParams);
        return false;
    });

    function getMonitor(pageParams) {
        var url = globalHost +'/api/v1/admin/chart/monitorSystemCdr?';
		var param="";
		if (searchParams.interval) {
			param += 'period=' + searchParams.interval;
		}else{
			param += '&period=6h'
		}
		
        $.ajax({
            type: 'GET',
            url: url+param,
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    records = res.data; 
                    if(res.data != null){
						 monitorSystemCdr(records);
					}					
                }			
            },
            error: function(err) {
                layer.alert('获取系统cdr失败', {
                    icon: 0
                })
            }
        });
		
    };
	

   function monitorSystemCdr(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-system-cdrfile'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: 'dacdr文件积压统计图'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
				        data: ['cdr文件积压总数', 'cdr压缩包积压总数']
				    },
				    grid: {
						left: '3%',
						right: '4%',
						bottom: '3%',
						containLabel: true
				    },
				    toolbox: {
						feature: {
						    saveAsImage: {}
						}
				    },
				    xAxis: {
						type: 'category',
						boundaryGap: false,
						data: []
				   },
				   dataZoom: [{
						  type: 'slider',
						  show: true,
						  xAxisIndex: [0],
						  left: '9%',
						  bottom: -5,
						  start: 0,
						  end: 100 //初始化滚动条
					  }],
				    yAxis: [
						{
							//设置类别
							type: 'value',
							//y轴刻度
							axisLabel: {
							//设置y轴数值为%
							formatter: '{value}',
							},
				        }
				    ],
				});
				  //渲染折线图
				echartsRecords.setOption({
				   xAxis: {
				   data: resu.timeList
				   },
				   series: [{
						name: 'cdr文件积压总数',
						type: 'line',
						smooth: true,
						data: resu.totalInSubmitNum
					},
					{
						name: 'cdr压缩包积压总数',
						type: 'line',
						smooth: true,
						data: resu.totalOutSubmitNum
					}]
				});
   }

    function getMonitorLogging(pageParams) {
        var url = globalHost +'/api/v1/admin/chart/monitorLoggingSystemCdr?';
                var param="";
                if (searchParams.interval) {
                        param += 'period=' + searchParams.interval;
                }else{
                        param += '&period=6h'
                }

        $.ajax({
            type: 'GET',
            url: url+param,
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    records = res.data;
                    if(res.data != null){
                                                 monitorLoggingSystemCdr(records);
                                        }
                }
            },
            error: function(err) {
                layer.alert('获取系统cdr失败', {
                    icon: 0
                })
            }
        });

    };

    function monitorLoggingSystemCdr(resu){
            var echartsRecords = echarts.init(document.getElementById('echarts-system-loggingcdrfile'), 'walden');
                          // 显示标题，图例和空的坐标轴
                        echartsRecords.setOption({
                                    title: {
                                            text: 'loggingcdr文件积压统计图'
                                    },
                                    tooltip: {
                                        trigger: 'axis'
                                    },
                                    legend: {
                                        data: ['cdr文件积压总数', 'cdr压缩包积压总数']
                                    },
                                    grid: {
                                                left: '3%',
                                                right: '4%',
                                                bottom: '3%',
                                                containLabel: true
                                    },
                                    toolbox: {
                                                feature: {
                                                    saveAsImage: {}
                                                }
                                    },
                                    xAxis: {
                                                type: 'category',
                                                boundaryGap: false,
                                                data: []
                                   },
                                   dataZoom: [{
                                                  type: 'slider',
                                                  show: true,
                                                  xAxisIndex: [0],
                                                  left: '9%',
                                                  bottom: -5,
                                                  start: 0,
                                                  end: 100 //初始化滚动条
                                          }],
                                    yAxis: [
                                                {
                                                        //设置类别
                                                        type: 'value',
                                                        //y轴刻度
                                                        axisLabel: {
                                                        //设置y轴数值为%
                                                        formatter: '{value}',
                                                        },
                                        }
                                    ],
                                });
                                  //渲染折线图
                                echartsRecords.setOption({
                                   xAxis: {
                                   data: resu.timeList
                                   },
                                   series: [{
                                                name: 'cdr文件积压总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.totalInSubmitNum
                                        },
                                        {
                                                name: 'cdr压缩包积压总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.totalOutSubmitNum
                                        }]
                                });
   }

   
});
