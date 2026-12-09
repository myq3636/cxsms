layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4',
	soulTable: 'soulTable',
    tableChild: 'tableChild',
    tableMerge: 'tableMerge',
    tableFilter: 'tableFilter'
});


layui.use(['laydate', 'formSelects', 'laypage', 'table', 'soulTable','form'], function() {
    var laydate = layui.laydate;
    var laypage = layui.laypage;
    var formSelects = layui.formSelects;
    var form = layui.form;
    var searchParams = {};
    var currentPageParams = {};
    var records;
	var selectCustomer;
	var table = layui.table,
	    tableMerge = layui.soulTable;

	getMonitor(records);
	form.on('submit(search)', function(data) {
        searchParams = data.field;
        getMonitor(searchParams);
        return false;
    });

    getCustomers();
	getCountry();
	
    function getCustomers() {
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/customer/list',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    $("#customer").append('<option value=></option>');
                    for (var i = 0; i < res.data.customer.length; i++) { 
                        $("#customer").append('<option value='+res.data.customer[i].ssid+'>'+res.data.customer[i].customerName+'</option>');					
                    }; 
					$("#dc").append('<option value=></option>');
                    for (var i = 0; i < res.data.dc.length; i++) { 
                        $("#dc").append('<option value='+res.data.dc[i].ssid+'>'+res.data.dc[i].customerName+'</option>');					
                    }					
					form.render();
                }
            },
            error: function(err) {
                layer.alert('customer获取失败', {
                    icon: 2
                })
            }
        })
    }

	
	function getCountry() {
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/country/list',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    var arr = [{ name: 'all', value: -1 }];
                    $("#country").append('<option value=></option>');
                    for (var i = 0; i < res.data.country.length; i++) { 
                        $("#country").append('<option value='+res.data.country[i].sn+'>'+res.data.country[i].name+'</option>');					
                    }                   					
					form.render();
                }
            },
            error: function(err) {
                layer.alert('country获取失败', {
                    icon: 2
                })
            }
        })
    }
	

    //getMonitor({});

    function getMonitor(pageParams) {
		var param="";
        if (searchParams.customer) {
            param += 'customerId='+searchParams.customer	
        }else{
			param += 'customerId=0'
		}
		if (searchParams.country) {
                param += '&country=' + searchParams.country;
		}else{
			param += '&country=0'
		}
		if (searchParams.dc) {
			param += '&dc=' + searchParams.dc;
		}else{
			param += '&dc=0'
		}
		if (searchParams.interval) {
			param += '&period=' + searchParams.interval;
		}else{
			param += '&period=6h'
		}
		
     var url = globalHost +'/api/v1/admin/chart/monitorCR?';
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
					if(res.data != null){
						records = res.data; 
						monitorCRSuccRatio(records);
						monitorCRSubmit(records);
					}                                     
                } 
				
            },
            error: function(err) {
                layer.alert('DR获取失败', {
                    icon: 0
                })
            }
        })		

      var url = globalHost +'/api/v1/admin/chart/monitorHalfHourCR?';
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
                                        if(res.data != null){
                                                records = res.data;
                                                monitorHalfHourCRSuccRatio(records);
                                                monitorHalfHourCRSubmit(records);
                                        }
                }

            },
            error: function(err) {
                layer.alert('DR获取失败', {
                    icon: 0
                })
            }
        })
		
var url = globalHost +'/api/v1/admin/chart/monitorHourCR?';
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
                                        if(res.data != null){
                                                records = res.data;
                                                monitorHourCRSuccRatio(records);
                                                monitorHourCRSubmit(records);
                                        }
                }

            },
            error: function(err) {
                layer.alert('DR获取失败', {
                    icon: 0
                })
            }
        })
	
    };
	

   
   function monitorCRSuccRatio(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-cr-ratio'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: 'CR成功率统计图'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
				        data: ['SG成功率','TH成功率','MY成功率','ID成功率','PH成功率','VN成功率']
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
                                                name: 'SG成功率',
						type: 'line',
						smooth: true,
						data: resu.sgSuccRatio
					},{
                                                name: 'TH成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.thSuccRatio
                                        },{
                                                name: 'MY成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.mySuccRatio
                                        },{
                                                name: 'ID成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.idSuccRatio
                                        },{
                                                name: 'PH成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.phSuccRatio
                                        },{
                                                name: 'VN成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.vnSuccRatio
                                        }]
				});
   }
  
    
   function monitorCRSubmit(resu){
            var echartsRecords = echarts.init(document.getElementById('echarts-cr-submit'), 'walden');
                          // 显示标题，图例和空的坐标轴
                        echartsRecords.setOption({
                                    title: {
                                            text: 'CR消息总数'
                                    },
                                    tooltip: {
                                        trigger: 'axis'
                                    },
                                    legend: {
                                        data: ['SG消息总数','TH消息总数','MY消息总数','ID消息总数','PH消息总数','VN消息总数']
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
                                                name: 'SG消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.sgTotalNum
                                        },{
                                                name: 'TH消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.thTotalNum
                                        },{
                                                name: 'MY消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.myTotalNum
                                        },{
                                                name: 'ID消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.idTotalNum
                                        },{
                                                name: 'PH消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.phTotalNum
                                        },{
                                                name: 'VN消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.vnTotalNum
                                        }]
                                });
   }
	

function monitorHalfHourCRSuccRatio(resu){
            var echartsRecords = echarts.init(document.getElementById('echarts-halfhour-cr-ratio'), 'walden');
                          // 显示标题，图例和空的坐标轴
                        echartsRecords.setOption({
                                    title: {
                                            text: '最近半个小时累计CR成功率统计图'
                                    },
                                    tooltip: {
                                        trigger: 'axis'
                                    },
                                    legend: {
                                        data: ['SG成功率','TH成功率','MY成功率','ID成功率','PH成功率','VN成功率']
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
                                                name: 'SG成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.sgSuccRatio
                                        },{
                                                name: 'TH成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.thSuccRatio
                                        },{
                                                name: 'MY成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.mySuccRatio
                                        },{
                                                name: 'ID成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.idSuccRatio
                                        },{
                                                name: 'PH成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.phSuccRatio
                                        },{
                                                name: 'VN成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.vnSuccRatio
                                        }]
                                });
   }


   function monitorHalfHourCRSubmit(resu){
            var echartsRecords = echarts.init(document.getElementById('echarts-halfhour-cr-submit'), 'walden');
                          // 显示标题，图例和空的坐标轴
                        echartsRecords.setOption({
                                    title: {
                                            text: '最近半个小时累计CR消息总数'
                                    },
                                    tooltip: {
                                        trigger: 'axis'
                                    },
                                    legend: {
                                        data: ['SG消息总数','TH消息总数','MY消息总数','ID消息总数','PH消息总数','VN消息总数']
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
                                                name: 'SG消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.sgTotalNum
                                        },{
                                                name: 'TH消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.thTotalNum
                                        },{
                                                name: 'MY消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.myTotalNum
                                        },{
                                                name: 'ID消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.idTotalNum
                                        },{
                                                name: 'PH消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.phTotalNum
                                        },{
                                                name: 'VN消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.vnTotalNum
                                        }]
                                });
   }

function monitorHourCRSuccRatio(resu){
            var echartsRecords = echarts.init(document.getElementById('echarts-hour-cr-ratio'), 'walden');
                          // 显示标题，图例和空的坐标轴
                        echartsRecords.setOption({
                                    title: {
                                            text: '最近1个小时累计CR成功率统计图'
                                    },
                                    tooltip: {
                                        trigger: 'axis'
                                    },
                                    legend: {
                                        data: ['SG成功率','TH成功率','MY成功率','ID成功率','PH成功率','VN成功率']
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
                                                name: 'SG成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.sgSuccRatio
                                        },{
                                                name: 'TH成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.thSuccRatio
                                        },{
                                                name: 'MY成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.mySuccRatio
                                        },{
                                                name: 'ID成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.idSuccRatio
                                        },{
                                                name: 'PH成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.phSuccRatio
                                        },{
                                                name: 'VN成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.vnSuccRatio
                                        }]
                                });
   }


   function monitorHourCRSubmit(resu){
            var echartsRecords = echarts.init(document.getElementById('echarts-hour-cr-submit'), 'walden');
                          // 显示标题，图例和空的坐标轴
                        echartsRecords.setOption({
                                    title: {
                                            text: '最近1个小时累计CR消息总数'
                                    },
                                    tooltip: {
                                        trigger: 'axis'
                                    },
                                    legend: {
                                        data: ['SG消息总数','TH消息总数','MY消息总数','ID消息总数','PH消息总数','VN消息总数']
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
                                                name: 'SG消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.sgTotalNum
                                        },{
                                                name: 'TH消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.thTotalNum
                                        },{
                                                name: 'MY消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.myTotalNum
                                        },{
                                                name: 'ID消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.idTotalNum
                                        },{
                                                 name: 'PH消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.phTotalNum
                                        },{
                                                name: 'VN消息总数',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.vnTotalNum
                                        }]
                                });
   }
   
   window.reloadView = function () {
          window.location.reload();
      }

    setInterval('reloadView()',300000); 
   
});
