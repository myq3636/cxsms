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
	

    getMonitor({});

    function getMonitor(pageParams) {
        var url = globalHost +'/api/v1/admin/chart/monitorSubmit?';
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

                } else {
                    $('.user-list').append('<tr><td colspan="7" class="not-user"">暂无数据</td></tr>');
                }

                monitorSubmit(records);
				monitorSubmitRatio(records);
            },
            error: function(err) {
                layer.alert('submit获取失败', {
                    icon: 0
                })
            }
        });

	url = globalHost +'/api/v1/admin/chart/monitorDR?';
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
						monitorDR(records);
						monitorDRSuccRatio(records);
					}                                     
                } 
				
            },
            error: function(err) {
                layer.alert('DR获取失败', {
                    icon: 0
                })
            }
        })		
	
	url = globalHost +'/api/v1/admin/chart/monitorLatency?';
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
						monitorLatencyRatio(records);				
					}                                     
                } 
				
            },
            error: function(err) {
                layer.alert('latency获取失败', {
                    icon: 0
                })
            }
        })
		
	url = globalHost +'/api/v1/admin/chart/monitorCurrentMsg?';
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
						monitorCurrentMsg(records);				
					}                                     
                } 
				
            },
            error: function(err) {
                layer.alert('实时消息获取失败', {
                    icon: 0
                })
            }
        })

		url = globalHost +'/api/v1/admin/chart/monitorLatencyDistribute?';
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
						monitorLatencyDistribute(records);				
					}                                     
				} 
				
			},
			error: function(err) {
				layer.alert('latency获取失败', {
					icon: 0
				})
			}
		})

		
		url = globalHost +'/api/v1/admin/chart/monitorDuplicateNum?';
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
						monitorDuplicateNum(records);				
					}                                     
				} 
				
			},
			error: function(err) {
				layer.alert('latency获取失败', {
					icon: 0
				})
			}
		})
		
		url = globalHost +'/api/v1/admin/chart/monitorPeerVolumnSum?';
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
						monitorPeerVolumnSum(records);				
					}                                     
				} 
				
			},
			error: function(err) {
				layer.alert('PeerVolume获取失败', {
					icon: 0
				})
			}
		})
    		
	
	url = globalHost +'/api/v1/admin/chart/monitorCountrySummary?';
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
						monitorCountrySummary(res.data);
					}                                     
                } 
				
            },
            error: function(err) {
                layer.alert('country获取失败', {
                    icon: 0
                })
            }
        })		
        var topSenderParam = '';
        if (searchParams.customer) {
            topSenderParam += 'customerId='+searchParams.customer
        }else{
                        topSenderParam += 'customerId=0'
                }
                if (searchParams.country) {
                      topSenderParam += '&country=' + searchParams.country;
                }else{
                        topSenderParam += '&country=0'
                }
                if (searchParams.dc) {
                        topSenderParam += '&dc=' + searchParams.dc;
                }else{
                        topSenderParam += '&dc=0'
                }
          var top3dSenderParam= topSenderParam;
              top3dSenderParam+= '&period=3d'

        url = globalHost +'/api/v1/admin/chart/monitorTop20SendersReport?';
                $.ajax({
                        type: 'GET',
                        url: url+top3dSenderParam,
                        dataType: 'json',
                        headers: {
                                'Content-Type': 'application/json;charset=utf-8',
                                'Authorization': localStorage.getItem('token')
                        },
                        success: function(res) {
                                if (res.code === 200) {
                                        if(res.data != null){
                                                records = res.data;
                                                monitorLatest3daysTopSender(records);
                                        }
                                }

                        },
                        error: function(err) {
                                layer.alert('latency获取失败', {
                                        icon: 0
                                })
                        }
                })

         var top1dSenderParam= topSenderParam;
              top1dSenderParam+= '&period=1d'

        url = globalHost +'/api/v1/admin/chart/monitorTop20SendersReport?';
                $.ajax({
                        type: 'GET',
                        url: url+top1dSenderParam,
                        dataType: 'json',
                        headers: {
                                'Content-Type': 'application/json;charset=utf-8',
                                'Authorization': localStorage.getItem('token')
                        },
                        success: function(res) {
                                if (res.code === 200) {
                                        if(res.data != null){
                                                records = res.data;
                                                monitorLatest1daysTopSender(records);
                                        }
                                }

                        },
                        error: function(err) {
                                layer.alert('latency获取失败', {
                                        icon: 0
                                })
                        }
                })
		
    };
	

   function monitorSubmit(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-records'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: 'Submit统计图'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
				        data: ['insubmit总数', 'outsubmit总数']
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
						name: 'insubmit总数',
						type: 'line',
						smooth: true,
						data: resu.totalInSubmitNum
					},
					{
						name: 'outsubmit总数',
						type: 'line',
						smooth: true,
						data: resu.totalOutSubmitNum
					}]
				});
                                 echartsRecords.on('click', function (params) {
                        localStorage.removeItem('m_c_customer');
                        localStorage.removeItem('m_c_country');
                        localStorage.removeItem('m_c_dc');
                                if(searchParams.customer){
                                  localStorage.setItem('m_c_customer', searchParams.customer);
                                }else{
                                  localStorage.setItem('m_c_customer', 0);
                                }
                                if(searchParams.country){
                                  localStorage.setItem('m_c_country', searchParams.country);
                                }else{
                                  localStorage.setItem('m_c_country',0);
                                }
                                if(searchParams.dc){
                                  localStorage.setItem('m_c_dc', searchParams.dc);
                                }else{
                                  localStorage.setItem('m_c_dc', 0);
                                }
                                localStorage.setItem('m_c_time', params.name);
                var index = layer.open({
                    title: '查询监控',
                    type: 2,
                    shade: 0.2,
                    maxmin:true,
                    shadeClose: true,
                    area: ['80%', '80%'],
                    content: '../html/monitor-chart-country-sub.html',
                });
               });
   }
   
   function monitorCurrentMsg(msg){
	    var echartsRecords = echarts.init(document.getElementById('echarts-current-msg'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: '实时发送成功消息统计图'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
                                         padding: [0,500,0,20],
				        data: ['outsubmit总数', 'indr总数']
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
				   data: msg.timeList
				   },
				   series: [{
						name: 'outsubmit总数',
						type: 'line',
						smooth: true,
						data: msg.totalOutSubmitNum
					},
					{
						name: 'indr总数',
						type: 'line',
						smooth: true,
						data: msg.totalINDRNum
					}]
				});
   }
   
   
   function monitorSubmitRatio(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-submit-ratio'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: 'Submit成功率统计图'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
						padding: [0,0,0,280],
				        data: ['insubmit成功率', 'outsubmit成功率']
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
						name: 'insubmit成功率',
						type: 'line',
						smooth: true,
						data: resu.inSubmitSuccessRatio
					},
					{
						name: 'outsubmit成功率',
						type: 'line',
						smooth: true,
						data: resu.outSubmitSuccessRatio
					}]
				});
   }
   
   function monitorDR(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-drs'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: 'DR统计图'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
				        data: ['inDR总数', 'outDR总数']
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
						name: 'inDR总数',
						type: 'line',
						smooth: true,
						data: resu.totalINDRNum
					},
					{
						name: 'outDR总数',
						type: 'line',
						smooth: true,
						data: resu.totalOutDRNum
					}]
				});
   }
   
   function monitorDRSuccRatio(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-drs-ratio'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: 'DR成功率统计图'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
				        data: ['inDR成功率', 'outDR成功率']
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
						name: 'inDR成功率',
						type: 'line',
						smooth: true,
						data: resu.inDRSuccessRatio
					},
					{
						name: 'outDR成功率',
						type: 'line',
						smooth: true,
						data: resu.outDRSuccessRatio
					}]
				});
   }
   
   function monitorLatencyRatio(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-latency'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: '时延统计'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
                                        padding: [0,0,0,280],
				        data: ['out-insubmit时延', 'outdr-outsubmit时延', 'indr-outdr时延']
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
							formatter: '{value}ms',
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
						name: 'out-insubmit时延', 
						type: 'line',
						smooth: true,
						data: resu.submitLC
					},{
						name: 'outdr-outsubmit时延', 
						type: 'line',
						smooth: true,
						data: resu.outDRLC
					},
					{
						name: 'indr-outdr时延',
						type: 'line',
						smooth: true,
						data: resu.inDRLC
					}]
				});
   }
   
   function monitorLatencyDistribute(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-distribute-latency'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: '最近24小时时延分布统计'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
                                        top: '5%',
				        data: ['less15S数量','bw15and30S数量','bw30and45S数量','bw45Sand1m数量', 'bw1and5m数量', 'bw5and15m数量', 'more15m数量','noDR数量']
				    },
				    grid: {
						left: '3%',
						right: '4%',
						bottom: '3%',
                                                top: '20%',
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
                                                name: 'less15S数量',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.less15Sec
                                        },{
                                                name: 'bw15and30S数量',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.b15a30Sec
                                        },{
                                                name: 'bw30and45S数量',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.b30a45Sec
                                        },{
                                                name: 'bw45Sand1m数量',
                                                type: 'line',
                                                smooth: true,
                                                data: resu.less1MNum
					},{
						name: 'bw1and5m数量', 
						type: 'line',
						smooth: true,
						data: resu.b1a5MNum
					},{
						name: 'bw5and15m数量', 
						type: 'line',
						smooth: true,
						data: resu.b5a15MNum
					},{
						name: 'more15m数量', 
						type: 'line',
						smooth: true,
						data: resu.morethan15MNum
					},{
						name: 'noDR数量',
						type: 'line',
						smooth: true,
						data: resu.nodrNum
					}]
				});
   }
   
   function monitorDuplicateNum(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-duplicate-number'), 'walden');
			  // 显示标题，图例和空的坐标轴
			echartsRecords.setOption({
				    title: {
					    text: '基于国家级别的最近24小时重复号码统计'
				    },
				    tooltip: {
				        trigger: 'axis'
				    },
				    legend: {
				        data: ['重复号码数量', '重复号码比例(%)', 'total号码数量'],
						selected: {
							'重复号码数量': true,
							'重复号码比例(%)': true,
							'total号码数量': false
						}
						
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
						name: '重复号码数量', 
						type: 'line',
						smooth: true,
						data: resu.duplicateNumber
					},{
						name: '重复号码比例(%)', 
						type: 'line',
						smooth: true,
						data: resu.duplicateNumberPercentage
					},{
						name: 'total号码数量', 
						type: 'line',
						smooth: true,
						data: resu.totalNumber
					}]
				});
   }
   
   function monitorPeerVolumnSum(records) {
       table.render({
        elem: '#currentTableId'
        ,height: 500
        ,page: true
		,data: records		
        ,cols: [[
            {field: 'countryName', merge: true, title: '国家名', width:200},		
			{field: 'customer', merge: true, title: '客户', width:150},			          
			{field: 'vendor', title: '通道', width:150},
			{field: 'insubmitNum', title: 'InSubmit总数',width:150},
            {field: 'ossid', title: '客户id',hide:true, width:100},	
            {field: 'rssid', title: '通道id',hide:true, width:100},	
            {field: 'sn', title: '国家缩写',hide:true, width:100},			
			{fixed: 'right', title:'操作', toolbar: '#toolbarDemo', width:100}
            
        ]]
        ,done: function () {
            tableMerge.render(this)
        }
    }); 
    }
	
	table.on('tool(currentTableFilter)', function (obj) {
            if (obj.event === 'query') {  // 监听添加操作
			    var data = obj.data;
				localStorage.removeItem('m_ossid');
		        localStorage.removeItem('m_sn');
		        localStorage.removeItem('m_rssid');
				localStorage.setItem('m_sn', data.sn);
				localStorage.setItem('m_ossid', data.ossid);
				localStorage.setItem('m_rssid', data.rssid);
                var index = layer.open({
                    title: '查询监控',
                    type: 2,
                    shade: 0.2,
                    maxmin:true,
                    shadeClose: true,
                    area: ['100%', '100%'],
                    content: '../html/monitor-chart-sub.html',
                });                
            }
        });
   
   function monitorCountrySummary(resu){
	    var echartsRecords = echarts.init(document.getElementById('echarts-country'), 'walden');
			echartsRecords.setOption ({
					tooltip: {
						trigger: 'axis',
						axisPointer: {            // 坐标轴指示器，坐标轴触发有效
							type: 'shadow'        // 默认为直线，可选为：'line' | 'shadow'
						}
					},
					legend: {
						data: ['insubmit总数', 'insubmit失败数', 'outsubmit总数', 'outsubmit失败数','inDR总数', 'inDR失败数', 'outDR总数', 'outDR失败数' ],
                                                selected: {
                                                       'insubmit失败数': false,
                                                       'outsubmit总数': false, 
                                                       'outsubmit失败数': false,
                                                       'inDR总数': false, 
                                                       'inDR失败数': false, 
                                                       'outDR总数': false, 
                                                       'outDR失败数': false
                                               }
					},
					grid: {
						left: '3%',
						right: '4%',
						bottom: '3%',
						containLabel: true
					},
					xAxis: {
						type: 'value'
					},
					yAxis: {
						type: 'category',
						data: resu.snList
					},
					series: [
						{
							name: 'insubmit总数',
							type: 'bar',
							stack: '总量',
							label: {
								show: false,
								position: 'insideRight'
							},
							data: resu.totalInSubmitNum
						},
						{
							name: 'insubmit失败数',
							type: 'bar',
							stack: '总量',
							label: {
								show: false,
								position: 'insideRight'
							},
							data: resu.failInSubmitNum
						},
						{
							name: 'outsubmit总数',
							type: 'bar',
							stack: '总量',
							label: {
								show: false,
								position: 'insideRight'
							},
							data: resu.totalOutSubmitNum
						},
						{
							name: 'outsubmit失败数',
							type: 'bar',
							stack: '总量',
							label: {
								show: false,
								position: 'insideRight'
							},
							data: resu.failOutSubmitNum
						},
						{
							name: 'inDR总数',
							type: 'bar',
							stack: '总量',
							label: {
								show: false,
								position: 'insideRight'
							},
							data: resu.totalINDRNum
						},
						{
							name: 'inDR失败数',
							type: 'bar',
							stack: '总量',
							label: {
								show: false,
								position: 'insideRight'
							},
							data: resu.failInDRNum
						},
						{
							name: 'outDR总数',
							type: 'bar',
							stack: '总量',
							label: {
								show: false,
								position: 'insideRight'
							},
							data: resu.totalOutDRNum
						},
						{
							name: 'outDR失败数',
							type: 'bar',
							stack: '总量',
							label: {
								show: false,
								position: 'insideRight'
							},
							data: resu.failOutDRNum
						}
						
					]
				});
	   
	   
   };

   function monitorLatest3daysTopSender(resu){
       var chart = echarts.init(document.getElementById('top-sender-latest3days'));
        option = {
            tooltip : {
                trigger: 'axis',
                axisPointer : {            // 坐标轴指示器，坐标轴触发有效
                    type : 'shadow'        // 默认为直线，可选为：'line' | 'shadow'
                }
            },
            legend: {
                data:['前三天Top20Sender发送量','今天对应sender发送量']
            },
            grid: {
                left: '3%',
                right: '4%',
                bottom: '3%',
                containLabel: true
            },
            xAxis : [
                {
                    type : 'value',
                    splitLine:{
                　　　　show:false
                　　},
                    //横坐标的负半轴的  "坐标轴" 上显示是正数
                    axisLabel:{
                        show:true,//不显示坐标轴的数字
                        formatter:function(value){
                            return Math.abs(value);
                        }
                    }
                }
            ],
            yAxis : [
                {
                    show:true,//纵坐标显示
                    type : 'category',
                    position:'inside',//纵向坐标显示位置 可选为：left | right
                    axisTick : {show: false},
                    splitArea : {show : true},
                    splitLine:{
                　　　　show:false//网格线不显示
                　　 },
                    data : resu.senders
                }
            ],
            color: ['#66CC99','#CC66CC'],
            series : [
                {
                    name:'前三天Top20Sender发送量',
                    type:'bar',
                    stack: '总量',
                    label: {
                        normal: {
                            show: true,
                            //position: "right",
                            /*
                            *处理横坐标负半轴这边的  "柱状"  显示的数
                            *后台传过来是负数，显示时是正数
                             */
                            formatter: function (value) {
                                 if(value.data<0){
                                    return -value.data;
                                }
                            },
                        }
                    },
                    data:resu.primaryVolume
                },
                {
                    name:'今天对应sender发送量',
                    type:'bar',
                    stack: '总量',
                    label: {
                        normal: {
                            show: true,
                            position: "right",
                            formatter: function (value) {
                                 if(value.data<0){
                                    return -value.data;
                                }
                            },
                        }

                    },
                    data:resu.slaveVolume
                }
            ]
        };
        chart.setOption(option);
    }


    function monitorLatest1daysTopSender(resu){
       var chart = echarts.init(document.getElementById('top-sender-latest1days'));
        option = {
            tooltip : {
                trigger: 'axis',
                axisPointer : {            // 坐标轴指示器，坐标轴触发有效
                    type : 'shadow'        // 默认为直线，可选为：'line' | 'shadow'
                }
            },
            legend: {
                data:['今天Top20Sender发送量','前三天对应sender发送量']
            },
            grid: {
                left: '3%',
                right: '4%',
                bottom: '3%',
                containLabel: true
            },
            xAxis : [
                {
                    type : 'value',
                    splitLine:{
                　　　　show:false
                　　},
                    //横坐标的负半轴的  "坐标轴" 上显示是正数
                    axisLabel:{
                        show:true,//不显示坐标轴的数字
                        formatter:function(value){
                            return Math.abs(value);
                        }
                    }
                }
            ],
            yAxis : [
                {
                    show:true,//纵坐标显示
                    type : 'category',
                    position:'inside',//纵向坐标显示位置 可选为：left | right
                    axisTick : {show: false},
                    splitArea : {show : true},
                    splitLine:{
                　　　　show:false//网格线不显示
                　　 },
                    data : resu.senders
                }
            ],
            color: ['#66CC99','#CC66CC'],
            series : [
                {
                    name:'今天Top20Sender发送量',
                    type:'bar',
                    stack: '总量',
                    label: {
                        normal: {
                            show: true,
                            //position: "right",
                            /*
                            *处理横坐标负半轴这边的  "柱状"  显示的数
                            *后台传过来是负数，显示时是正数
                             */
                            formatter: function (value) {
                                 if(value.data<0){
                                    return -value.data;
                                }
                            },
                        }
                    },
                    data:resu.primaryVolume
                },
                {
                    name:'前三天对应sender发送量',
                    type:'bar',
                    stack: '总量',
                    label: {
                        normal: {
                            show: true,
                            position: "right",
                            formatter: function (value) {
                                 if(value.data<0){
                                    return -value.data;
                                }
                            },
                        }

                    },
                    data:resu.slaveVolume
                }
            ]
        };
        chart.setOption(option);
    }

   
   function reloadView() {
          window.location.reload();
      };

    setInterval('reloadView()',300000); 
   
});
