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

    var priceList = {};
    getCustomers();
	getCountry();
	getPrices();
	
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
	
	function getPrices() {
        var url = globalHost +'/api/v1/admin/unit/showprice?ssid=0';
        $.ajax({
            type: 'GET',
            url: url,
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    //执行一个laypage实例
                    if (res.data) {
                        $('.not-message').css('display', 'none');
                        priceList = res.data;

                    } else {
                        $('.not-message').css('display', 'table-cell');
                    }

                } else {
                    layer.alert(res.message, {
                        icon: 2
                    })
                }
            },
            error: function(err) {
                layer.alert('路由获取失败', {
                    icon: 2
                })
            }
        })
    }
	
	form.on('select(country)', function (data) {
		var rssid = $("#dc option:selected").val();
		var cc = data.value;
		var priceCount = 0;
		var customerPrice = 0;
		var dcprice=0;
		console.log('country select value', cc);
		for(var t = 0; t < priceList.length; t++){				
				 
			if(rssid == priceList[t].ssid 
				 && priceList[t].sn ==cc){
					 dcprice = priceList[t].unitPrice;					 
					 break;
				 }
		}	
        $('.dcunit').val(dcprice);		
        form.render();
    });
	
	form.on('select(dc)', function (data) {
		var cc = $("#country option:selected").val();
		var rssid = data.value;
		var dcprice=0;
		console.log('country select value', rssid);
		for(var t = 0; t < priceList.length; t++){				
			if(rssid == priceList[t].ssid 
				 && priceList[t].sn ==cc){
					 dcprice = priceList[t].unitPrice;
					 break;
				 }
		}
        $('.dcunit').val(dcprice);		
        form.render();
    });
	

    form.on('submit(saveBtn)', function(data) {
        searchParams = data.field;        		
        addQuotation(searchParams);
        return false;
    });

    function addQuotation(searchParams) {
        var url = globalHost +'/api/v1/admin/quotation/add?';		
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
                    // 关闭弹出层
					layer.alert('添加报价成功', function(){
						
						var iframeIndex = parent.layer.getFrameIndex(window.name);
						//刷新主页面
						parent.layui.table.reload('currentTableId');
						parent.layer.close(iframeIndex);
						
					})

                } else {
                    layer.alert('添加报价失败', {
						icon: 0
					})
                }
				

            },
            error: function(err) {
                layer.alert('添加报价失败', function(){                    
					var iframeIndex = parent.layer.getFrameIndex(window.name);
					//刷新主页面
					parent.layui.table.reload('currentTableId');
					parent.layer.close(iframeIndex);
					
                })	
								
            }
			
			//layer.close(index);

			
			
        })
    }

    
});