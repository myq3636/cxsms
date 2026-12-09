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
      var customerNameList=["AliLocalDirCarrierC","BoriteleDirLocCarrierC","HKCMISLHQGNCC","HKCMISLHQITTC","HKCMIOTPGNCC","HKCMIOTPITTC","AlibabaBrandC","AliBrandCarrierC","AliCLDTransC","AliFullCoverC","AliLazadaTransC","AlipayBrandC","CainiaoHKMKTHQHTTPC","CainiaoHKOTPHQHTTPC","CainiaoSGOTPDirHTTPC","CMTransferC","CMTempReplaceC","QipengDirMKTC","QipengDirMKTNewPC","QipengTransC","QipengPromoC","QipengMKTC","TencentDirOTPSGC","CMIPSMSC","EAndOTPC","TokuDirectC"];
var customerSsidList=["684","2149","1167","1166","325","324","783","1350","182","762","764","784","1171","1170","1240","166","174","1079","1790","194","196","1661","565","237","963","1586"];
       for(var i=0;i<customerSsidList.length;i++){
          getMonitor(records, customerSsidList[i], customerNameList[i], i+1);
       }
        getMonitor(records, customerSsidList);
        form.on('submit(search)', function(data) {
        searchParams = data.field;
        for(var i=0;i<customerSsidList.length;i++){
          getMonitor(searchParams, customerSsidList[i], customerNameList[i], i+1);
       }
        return false;
    });

        getCountry();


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

    function getMonitor(pageParams, customer, cname, index) {
        var url = globalHost +'/api/v1/admin/chart/monitorSubmit?';
        var msgRecord = new Object();
        var ratioRecord = new Object();
                var param="";
        param += 'customerId='+customer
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
                    msgRecord = res.data;

                } else {
                    $('.user-list').append('<tr><td colspan="7" class="not-user"">暂无数据</td></tr>');
                }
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
                                                ratioRecord = res.data;
                                        }
                      monitorSubmit(cname, msgRecord, ratioRecord, index);
        monitorSubmitRatio(cname, msgRecord, ratioRecord, index);
                }

            },
            error: function(err) {
                layer.alert('DR获取失败', {
                    icon: 0
                })
            }
        })


    };


   function monitorSubmit(customer, msgRecord, ratioRecord, index){
            var echartsRecords = echarts.init(document.getElementById('echarts-records'+index), 'walden');
                          // 显示标题，图例和空的坐标轴
                        echartsRecords.setOption({
                                    title: {
                                            text: customer+'消息统计图'
                                    },
                                    tooltip: {
                                        trigger: 'axis'
                                    },
                                    legend: {
                                        orient: 'horizontal',
                                        x: 'right',
                                        y: 'top',
                                        padding:[30,50,0,0],
                                        data: ['insubmit总数', 'indr总数','outsubmit总数','outdr总数']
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
                                   data: msgRecord.timeList
                                   },
                                   series: [{
                                                name: 'insubmit总数',
                                                type: 'line',
                                                smooth: true,
                                                data: msgRecord.totalInSubmitNum
                                        },
                                        {
                                                name: 'indr总数',
                                                type: 'line',
                                                smooth: true,
                                                data: ratioRecord.totalINDRNum
                                        },{
                                                name: 'outsubmit总数',
                                                type: 'line',
                                                smooth: true,
                                                data: msgRecord.totalOutSubmitNum
                                        },
                                        {
                                                name: 'outdr总数',
                                                type: 'line',
                                                smooth: true,
                                                data: ratioRecord.totalOutDRNum
                                        }]
                                });
   }


   function monitorSubmitRatio(customer,msgRecord, ratioRecord, index){
            var echartsRecords = echarts.init(document.getElementById('echarts-submit-ratio'+index), 'walden');
                          // 显示标题，图例和空的坐标轴
                        echartsRecords.setOption({
                                    title: {
                                            text: customer+'成功率统计图'
                                    },
                                    tooltip: {
                                        trigger: 'axis'
                                    },
                                    legend: {
                                                orient: 'horizontal',
                                        x: 'right',
                                        y: 'top',
                                        padding:[30,50,0,0],
                                        data: ['insubmit成功率', 'indr成功率','outsubmit成功率','outdr成功率']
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
                                   data: msgRecord.timeList
                                   },
                                   series: [{
                                                name: 'insubmit成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: msgRecord.inSubmitSuccessRatio
                                        },
                                        {
                                                name: 'indr成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: ratioRecord.inDRSuccessRatio
                                        },{
                                                name: 'outsubmit成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: msgRecord.outSubmitSuccessRatio
                                        },
                                        {
                                                name: 'outdr成功率',
                                                type: 'line',
                                                smooth: true,
                                                data: ratioRecord.outDRSuccessRatio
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



   window.reloadView = function () {
          window.location.reload();
      }

    setInterval('reloadView()',300000);

});
