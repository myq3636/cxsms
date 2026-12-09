layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4',
	soulTable: 'soulTable',
    tableChild: 'tableChild',
    tableMerge: 'tableMerge',
    tableFilter: 'tableFilter'
});


layui.use(['laydate', 'formSelects', 'laypage', 'form', 'table', 'soulTable'], function() {
    var laydate = layui.laydate;
    var laypage = layui.laypage;
    var formSelects = layui.formSelects;
    var form = layui.form;
    var table = layui.table,
	    tableChild = layui.soulTable;
    var searchParams = {};
    var currentPageParams = {};
    var records;
    laydate.render({
        elem: '#start',
		type: 'datetime',
		min: -31,
		max: 1,
        done: function(value) {
            searchParams.startTime = value;
        }
    });
    laydate.render({
        elem: '#end',
		type: 'datetime',
		min: -31,
		max: 1,
        done: function(value) {
            searchParams.endTime = value;
			//getBatchLists();
        }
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

    form.on('submit(search)', function(data) {
        searchParams = data.field;
        var params;
        if (currentPageParams.limit) {
            currentPageParams.curr = 1;
            params = currentPageParams;
        } else {
            params = {};
			params['curr']=1;
			params['limit']=10;
        }		
        getCdrs(params);
        return false;
    });

    layui.formSelects.on('status', function(val) {
		console.log('formSelects', val)
        searchParams.status = val.value;
    });
    
    formSelects.data('status', 'local', {
        arr: [
            { 'name': 'insub成功', 'value': '1' },
            { 'name': 'insub失败', 'value': '2' },
			{ 'name': 'outsub成功', 'value': '3' },
			{ 'name': 'outsub失败', 'value': '4' },
            { 'name': 'outdr成功', 'value': '5' },
			{ 'name': 'outdr失败', 'value': '6' },
			{ 'name': 'indr成功', 'value': '7' },
			{ 'name': 'indr失败', 'value': '8' },
			{ 'name': 'no-outsub', 'value': '9' },
			{ 'name': 'no-outdr', 'value': '10' },
			{ 'name': 'no-indr', 'value': '11' },
            { 'name': '所有', 'value': ''}
        ]
    });
	
	layui.formSelects.on('mo', function(val) {		
        searchParams.mo = val.value;
    });
    
    formSelects.data('mo', 'local', {
        arr: [
            { 'name': 'MT', 'value': '1' },
            { 'name': 'MO', 'value': '2' }			
        ]
    });

    function getCdrs(pageParams) {
        var url = globalHost +'/api/v1/admin/sms/logging?';
		searchParams['pageIndex'] = pageParams.curr;
		searchParams['pageSize'] = pageParams.limit;
		var customer = searchParams.customer;
		var dc = searchParams.dc;
		if(searchParams.mo == 2){
			searchParams.customer = dc;
			searchParams.dc = customer;
		}
        $.ajax({
            type: 'POST',
            url: url,
            async: true,
            timeout: 310000,
       	    data: JSON.stringify(searchParams),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    records = res.data.records;
                    //执行一个laypage实例
                    laypage.render({
                        elem: 'test1',
                        count: res.data.total,
                        first: '首页',
                        last: '末页',
                        curr: pageParams.curr,
                        groups: 10,
                        layout: ['limit', 'prev', 'page', 'next', 'count', 'skip'],
                        limit: pageParams.limit,
                        limits: [10, 30, 50, 100],
                        jump: function(obj, first) {
                            currentPageParams = obj;                            
                            if (!first) {
                                getCdrs(obj);
                            } else {
								if(res.data){
									userAppendTrs(res.data.records,pageParams);
								}else{
									$('.sms-logging').append('<tr><td colspan="7" class="not-user"">暂无数据</td></tr>');
								}
                                
                            }
                        }
                    });

                } else {
                    $('.user-list').append('<tr><td colspan="7" class="not-user"">暂无数据</td></tr>');
					userAppendTrs(res.data.records);
                }

            },
            error: function(err) {
                layer.alert('数据获取异常', {
                    icon: 0
                })
				userAppendTrs(res.data.records,pageParams);
            }
			
        })
    }

    function userAppendTrs(records,pageParams) {
       table.render({
        elem: '#sms-logging'
        ,height: 500
        ,page: false
		,limit: pageParams.limit
		,data: records
		,overflow: 'title'
		,autoColumnWidth: {
            init: true
        }
        ,cols: [[
            {title: '#', width: 50, children:[
                {
                    title: '子表'
                    ,height: 600
					,limit: 50
                    ,data: function (d) {
                        // d 为当前行数据
                        console.log(d)
                        return d.smsLoggingFields;
                    }
                    ,page: false
                    ,cols: [[
                        {field: 'field', title: 'field', width:150, align:'center', templet: function(d){
							return '<div style="text-align:left">'+d.field+'</div>';
						}},
                        {field: 'value', title: 'value', align:'center', templet: function(d){
							return '<div style="text-align:left">'+d.value+'</div>';
						}}				                        
                    ]]
					,done: function () {
						tableChild.render(this)
					}
                }
            ]},
			
			/*Inmsgid outmsgid msgid status  vendor  senderID recipent country operator  msgtype in_conent  out_content inmsgsize outmsgsize insubmit_time outsubmit_time in_delivery_time out_deliver_type submit_latency DR_latency
			*/
			
            {field: 'msgID', title: 'msgid'},
			{field: 'statusText', width:70, title: 'status'},
			{field: 'customer', title: 'customer'},            
			{field: 'senderAddresses', title: 'insender'},
                        {field: 'outSender', title: 'outsender'},
			{field: 'recipientAddresses', title: 'recipent'},			
                        {field: 'operator', title: 'operator'},
			{field: 'insubmitTime', title: 'insubmitTime'},            
                        {field: 'vendor', title: 'vendor'},
			{field: 'outMsgID', title: 'outmsgid'},            
                        {field: 'outSubmitStatusCode', title: 'OutSubmitStatus'},
			{field: 'outDRStatusCode', title: 'OutDRStatus'},            
            {field: 'inContent', width:300, title: 'inContent', templet: function(d){
							return '<div style="text-align:left">'+d.inContent.replace(/</g, '&lt;').replace(/>/g, '&gt;')+'</div>';
	    					}},
            {field: 'outContent', width:300, title: 'outContent', templet: function(d){
                                                        return '<div style="text-align:left">'+d.outContent.replace(/</g, '&lt;').replace(/>/g, '&gt;')+'</div>';
                                                }}
            
        ]]
        ,done: function () {
            tableChild.render(this)
        }
    }); 
    }
	
	

	
	$(".export-users").click(function() {
        var e = globalHost + "/api/v1/admin/user/excel?";
         if (searchParams.startTime && searchParams.endTime) {
            e += 'startTime=' + (new Date(searchParams.startTime).valueOf()).toString() + '&endTime=' + (new Date(searchParams.endTime).valueOf()).toString();
            e += '&statusCode=' + searchParams.isRegister;
			e += '&batch=' + searchParams.batch;
        }
        $.ajax({
            type: "POST",
            url: e,
            headers: {
                "Content-Type": "application/json;charset=utf-8",
                Authorization: localStorage.getItem("token")
            },
            success: function(e) {
                if (e) {
                    var t = JSON.parse(e)
                      , a = new XMLHttpRequest;
                    a.open("GET", t, !0),
                    a.responseType = "blob",
                    a.setRequestHeader("Authorization", localStorage.getItem("token")),
                    a.onload = function() {
                        if (200 === this.status) {
                            var e = this.response
                              , t = new FileReader;
                            t.readAsDataURL(e),
                            t.onload = function(e) {
                                var t = document.createElement("a");
                                t.download = "user.xlsx",
                                t.href = e.target.result,
                                $("body").append(t),
                                t.click(),
                                $(t).remove()
                            }
                        }
                    }
                    ,
                    a.send()
                } else
                    layer.msg("数据不存在！", {
                        icon: 0,
                        time: 1e3
                    })
            },
            error: function(e) {
                layer.msg("导出失败！", {
                    icon: 0,
                    time: 1e3
                }),
                $(".export-users").attr({
                    disabled: !1
                })
            }
        })
    })
});
