layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});

layui.use(['layer','table', 'formSelects','form'], function() {
    var laypage = layui.laypage;
    var pageParams = {
        curr: 1,
        limit: 10
    };
	var form = layui.form;
    var formSelects = layui.formSelects;
	//dc list
	var dc;
	//countries
	var countries;
    var searchParams;
	var priceList = {};
    getCustomers();
	getCountry();
	form.on('submit(search)', function(data) {
		console.log(data.field);
        searchParams = data.field;		
        getRoutings(searchParams);		
        return false;
    });
	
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
                    dc=res.data.dc; 					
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
                    countries = res.data.country;					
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

    function getRoutings(pageParams) {
        var url = globalHost +'/api/v1/admin/routing/showRouting?customer=' + pageParams.customer;
		if (searchParams.country) {
            url += '&country=' + searchParams.country;
		}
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
                    if (res.data && res.data.infos && res.data.infos.length) {
                        $('.not-message').css('display', 'none');
                        RoutingAppendTrs(res.data.infos);

                    } else {
                         $('.admin-body').empty();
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
	

    function RoutingAppendTrs(routingInfo) {
        var trs = '';
        $('.admin-body').empty();		
        for (var i = 0; i < routingInfo.length; i++) {
			var type = '';
			switch (routingInfo[i].type){
				case 1:
					type = 'sender路由';
					 break;
				case 2:
					type = '内容关键字路由';
					 break;
				case 3:
					type = '国家码路由';
					 break;
                                case 4:
    type = '备份sender路由';
    break;
case 5:
    type = '备份内容关键字路由';
    break;
case 6:
    type = '备份国家码路由';
    break;
case 7:
    type = '备份sender路由1';
    break;
case 8:
    type = '备份内容关键字路由1';
    break;
case 9:
    type = '备份国家码路由1';
    break;
case 10:
    type = '备份sender路由2';
    break;
case 11:
    type = '备份内容关键字路由2';
    break;
case 12:
    type = '备份国家码路由2';
    break;
case 13:
    type = '备份sender路由3';
    break;
case 14:
    type = '备份内容关键字路由3';
    break;
case 15:
    type = '备份国家码路由3';
    break;
case 16:
    type = '备份sender路由4';
    break;
case 17:
    type = '备份内容关键字路由4';
    break;
case 18:
    type = '备份国家码路由4';
    break;
case 19:
    type = '备份sender路由5';
    break;
case 20:
    type = '备份内容关键字路由5';
    break;
case 21:
    type = '备份国家码路由5';
    break;
case 22:
    type = '备份sender路由6';
    break;
case 23:
    type = '备份内容关键字路由6';
    break;
case 24:
    type = '备份国家码路由6';
    break;
			}
			var customerprice="";
			var dcprice="";
			var dcpriceCount = 0;
			var cpriceCount = 0;
			var isUsCountryCode = false;
			var CAUnit={};
			var USUnit={};
            trs += '<tr id=' + routingInfo[i].id + ' name='+routingInfo[i].customerName+'>';
			if(isUsCountryCode){
				trs += '<td>' + '<a title="查看单价"><i ca.ounit="' + CAUnit.ounit + '" ca.runit="' + CAUnit.runit + '" name="'+routingInfo[i].customerName+ '" us.ounit="'+USUnit.ounit+'" us.runit="'+USUnit.runit+'" class="layui-icon showUnit" style="margin-left: 10px;">&#xe654;</i></a>' + '</td>'
				+'<td>' + type + '</td>' +
                '<td></td>';
			}else{
				trs += '<td>' + (Number(i) + 1) + '</td>' +
				'<td>' + type + '</td>' +
                '<td>' + routingInfo[i].countryName + '</td>';
			}
                
            trs +='<td>' + routingInfo[i].countryCode + '</td>' +
                '<td>' + routingInfo[i].vendor + '</td>' +
                '<td>' + routingInfo[i].ratio + '</td>' +
                '<td>' + routingInfo[i].rssid + '</td>' +
				'<td>' + routingInfo[i].contentTemplateId + '</td>' +
				'<td>' + routingInfo[i].contentKeywordId + '</td>' +
				'<td>' + routingInfo[i].sender + '</td>' +
                '</tr>'
        }
        $('.admin-body').append(trs);
    }

	
	
	function sleep(sleepTime){
		var start=new Date().getTime();
		while(true){
			if(new Date().getTime()-start>sleepTime){
				break;    
			}
		}
	}

    $('body').on('click', '.deleteRouting', function(e) {
        layer.confirm('确认删除该路由吗？', function(index) {
            //捉到所有被选中的，发异步进行删除
            $.ajax({
                type: 'POST',
                url: globalHost +'/api/v1/admin/routing/delete',
                dataType: 'json',
                headers: {
                    'Content-Type': 'application/json;charset=utf-8',
                    'Authorization': localStorage.getItem('token')
                },
                data: JSON.stringify({ id: e.currentTarget.id }),
                success: function(res) {
                    if (res.code === 200) {
                        layer.msg('删除成功', {
                            icon: 1
                        });
						sleep(2000);
                        getRoutings(searchParams);
                    } else {
                        layer.alert(res.message, {
                            icon: 2
                        })
                    }
                },
                error: function(err) {
                    layer.alert('删除失败', {
                        icon: 2
                    })
                }
            })
        });
    })
})
