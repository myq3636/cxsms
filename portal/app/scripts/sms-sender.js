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
		min: -200,
		max: 1,
        done: function(value) {
            searchParams.startTime = value;
        }
    });
    laydate.render({
        elem: '#end',
		type: 'datetime',
		min: -200,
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
            { 'name': '消息成功', 'value': '1' },
            { 'name': '消息失败', 'value': '2' },
			{ 'name': '状态成功', 'value': '7' },
			{ 'name': '状态失败', 'value': '8' },
			{ 'name': 'no-状态', 'value': '11' },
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
        var url = globalHost +'/api/v1/admin/chart/monitorTopSendersDetail?';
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
			data: JSON.stringify(searchParams),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    records = res.data;
                    userAppendTrs(res.data);
                } else {
                    $('.user-list').append('<tr><td colspan="7" class="not-user"">暂无数据</td></tr>');
					userAppendTrs(res.data);
                }

            },
            error: function(err) {
                layer.alert('数据获取异常', {
                    icon: 0
                })
				userAppendTrs(res.data);
            }
			
        })
    }

    function userAppendTrs(records) {
       table.render({
        elem: '#sms-sender'
        ,id: 'sender-export'
        ,toolbar: '#toolbarDemo'
        ,height: 800
        , limit: Number.MAX_VALUE
		,data: records
		,overflow: 'title'
		,autoColumnWidth: {
            init: true
        }
        ,cols: [[
            { type: 'numbers', title: '序号', width: 80, fixed: 'left' },			
            {field: 'sender', title: 'sender'},
			{field: 'country',  title: 'country'},
			{field: 'customer', title: 'customer'},            
			{field: 'vendor', title: 'vendor'},
			{field: 'volume', title: 'volume'},			
			{field: 'percentage', title: 'percentage'}            
            
        ]]
        ,done: function () {
            exportData=records;
        }
        
    }); 
    }

    $("#export-sender").click(function(){
                table.exportFile('sender-export',exportData, 'csv');
        })
	
     form.on('submit(export)', function(data) {
        searchParams = data.field;
        console.log('searchParams export', searchParams);
                downloadFile(searchParams);
                return false;
    });

        function downloadFile(searchParams) {
        var e = globalHost + "/api/v1/admin/sms/customer/excel?";

        $.ajax({
            type: "POST",
            url: e,
            data: JSON.stringify(searchParams),
            dataType: 'json',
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
                                t.download = "sms_detail.zip",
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
    }
});
