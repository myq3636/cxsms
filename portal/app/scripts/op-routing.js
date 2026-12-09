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
    var countryOPMap = new Map();
    var searchParams;
	var priceList = {};
        getCustomers();
	getCountry();
	getPrices();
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
                    $("#dc").append('<option value=></option>');
                    for (var i = 0; i < res.data.dc.length; i++) {
                        $("#dc").append('<option value='+res.data.dc[i].ssid+'>'+res.data.dc[i].customerName+'</option>');          
                    }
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

    form.on('submit(add)', function(data) {
        addRouting(data.field);
        return false;
    });

    function addRouting(params) {
        $.ajax({
            type: 'Post',
            url: globalHost +'/api/v1/admin/oprouting/add',
            data: JSON.stringify(params),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                   layer.alert('添加路由成功', {
                    icon: 6
                   })
                }
            },
            error: function(err) {
                layer.alert('添加路由失败', {
                    icon: 2
                })
            }
        })
    }

    form.on('submit(active)', function(data) {
        activeRouting(data.field);
        return false;
    });

    function activeRouting(params) {
        $.ajax({
            type: 'Post',
            url: globalHost +'/api/v1/admin/oprouting/active',
            data: JSON.stringify(params),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                   layer.alert('激活路由成功', {
                    icon: 6
                   })
                   getRoutings(searchParams);
                }
            },
            error: function(err) {
                layer.alert('激活路由失败', {
                    icon: 2
                })
            }
        })
    }


    form.on('submit(syncUnit)', function(data) {
        syncUnitPrice();
        return false;
    });

    function syncUnitPrice() {
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/oprouting/syncUnitPrice',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                   layer.alert('同步价格完成', {
                    icon: 6
                   })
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
                        countryOPMap.set(res.data.country[i].sn, res.data.country[i].opList);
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

    form.on('select(country)', function(data) {
        opList = countryOPMap.get(data.value);
        var optingstring = "";
         optingstring+="<option value=0>all op of country</option>";
        $.each(opList, function(i, item){
          optingstring+="<option value=\""+item.id+"\">"+item.operatorShortName+"-"+item.mccmnc+"</option>";
        });
        $("#opId").html('<option value=""></option>'+optingstring); 
        form.render('select');
    });


    function getRoutings(pageParams) {
        var url = globalHost +'/api/v1/admin/oprouting/showRouting?customer=' + pageParams.customer;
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


    function RoutingAppendTrs(routingInfo) {
        var trs = '';
        $('.admin-body').empty();		
        for (var i = 0; i < routingInfo.length; i++) {
			var type = '';
			switch (routingInfo[i].type){
                                case 0:
                                        type = '号码路由';
                                         break;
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
			}
                        var effectstatus = ""
                        switch (routingInfo[i].effect){
	case 0:
			effectstatus = '已生效';
			 break;
	case 1:
			effectstatus = '编辑';
			 break;
	case 2:
			effectstatus = '新增';
			 break;
	case 3:
			effectstatus = '删除';
			 break;
	case 4:
			effectstatus = 'GW异常';
			 break;
	case 5:
			effectstatus = 'PL异常';
			 break;
}
			var customerprice="";
			var dcprice="";
			var dcpriceCount = 0;
			var cpriceCount = 0;
			var isUsCountryCode = false;
			var CAUnit={};
			var USUnit={};
			console.log('priceList', priceList);
			for(var t = 0; t < priceList.length; t++){
                if(routingInfo[i].countryCode == 1){
					isUsCountryCode = true;
					if(routingInfo[i].ossid == priceList[t].ssid){
						if('CA' ==priceList[t].sn){
							CAUnit.ounit=priceList[t].unitPrice;
						}else if('US' ==priceList[t].sn){
							USUnit.ounit=priceList[t].unitPrice;
						}
					}
					if(routingInfo[i].rssid == priceList[t].ssid){
						if('CA' ==priceList[t].sn){
							CAUnit.runit=priceList[t].unitPrice;
						}else if('US' ==priceList[t].sn){
							USUnit.runit=priceList[t].unitPrice;
						}
					}
					
				}else{
					if(routingInfo[i].ossid == priceList[t].ssid 
				     && priceList[t].countryCode ==routingInfo[i].countryCode){
                         customerprice = priceList[t].unitPrice;						 
						 cpriceCount++;
					 }
					 
				if(routingInfo[i].rssid == priceList[t].ssid 
				     && priceList[t].countryCode ==routingInfo[i].countryCode){
						 dcprice = priceList[t].unitPrice;
						 dcpriceCount++;
					 }
				if(dcpriceCount >=1 && cpriceCount >=1){
					break;
				}
				}			
				
			}
            trs += '<tr id=' + routingInfo[i].id + ' name='+routingInfo[i].customerName+'>';
			if(isUsCountryCode){
				trs += '<td>' + '<a title="查看单价"><i ca.ounit="' + CAUnit.ounit + '" ca.runit="' + CAUnit.runit + '" name="'+routingInfo[i].customerName+ '" us.ounit="'+USUnit.ounit+'" us.runit="'+USUnit.runit+'" class="layui-icon showUnit" style="margin-left: 10px;">&#xe654;</i></a>' + '</td>'
                               + '<td>' + effectstatus + '</td>'
				+'<td>' + type + '</td>' +
                '<td></td>';
			}else{
				trs += '<td>' + (Number(i) + 1) + '</td>' +
                                 '<td>' + effectstatus + '</td>'+
				'<td>' + type + '</td>' +
                '<td>' + routingInfo[i].countryName + '</td>';
			}
                
            trs +='<td title="'+routingInfo[i].countryCode+'" style="white-space: nowrap;text-overflow: ellipsis;overflow: hidden; width:10%" >' + routingInfo[i].countryCode + '</td>' +
                                '<td>' + routingInfo[i].operatorName + '</td>' +
				'<td>' + customerprice + '</td>' +
                '<td>' + routingInfo[i].vendor + '</td>' +
                '<td>' + routingInfo[i].rssid + '</td>' +
				'<td>' + dcprice + '</td>' +
                                '<td>' + routingInfo[i].priority + '</td>' +
				'<td>' + routingInfo[i].ratio + '</td>' +
				'<td>' + routingInfo[i].contentKeywordId + '</td>' +
				'<td>' + routingInfo[i].sender + '</td>' +
                '<td>'+
				'<a title="编辑"><i id="' + routingInfo[i].id + '" name="'+routingInfo[i].customerName+ '" ossid="'+routingInfo[i].ossid+'" class="layui-icon editRouting" >&#xe642;</i></a>'+
				'<a title="删除"><i id="' + routingInfo[i].id + '" name="'+routingInfo[i].customerName+'" class="layui-icon deleteRouting" >&#xe640;</i></a>'+
				'</td>' +
                '</tr>'
        }
        $('.admin-body').append(trs);
    }

	
	$('body').on('click', '.addRouting', function(e) {
		//删除localstorerage value
		localStorage.removeItem('id');
		localStorage.removeItem('type');
		localStorage.removeItem('countryName');
		localStorage.removeItem('countryCode');
		localStorage.removeItem('vendor');
		localStorage.removeItem('contentKeywordid');
		localStorage.removeItem('ratio');
		localStorage.removeItem('priority');
		localStorage.removeItem('sender');
		localStorage.removeItem('customerName');
		localStorage.removeItem('dc');
		localStorage.removeItem('countries');
		localStorage.removeItem('ossid');
		localStorage.removeItem('rssid');
		localStorage.removeItem('dcunit');
		localStorage.removeItem('customerunit');
		localStorage.removeItem('priceList');
		
		var trObj = $(e.currentTarget).parents("tr")
		console.log('trObj', trObj);
		localStorage.setItem('customerName', e.currentTarget.getAttribute("name"));
		localStorage.setItem('ossid', e.currentTarget.getAttribute("ossid"));
		var priceListJson = JSON.stringify(priceList);
		localStorage.setItem('priceList', priceListJson);
		var tdObj = $(e.currentTarget).parents("tr").children("td");
		localStorage.setItem('customerunit', tdObj.eq(4).text());
	  var dcJson = JSON.stringify(dc); 
	  localStorage.setItem('dc', dcJson);
	  var countriesJson = JSON.stringify(countries);
	  localStorage.setItem('countries', countriesJson);
		x_admin_show('添加路由', './update-routing.html', 500, 600);
        //layer.close(index);
        
    })
	
	$('body').on('click', '.showUnit', function(e) {
		//删除localstorerage value
		localStorage.removeItem('ca');
		localStorage.removeItem('us');
		localStorage.removeItem('customerName');
		localStorage.removeItem('vendorName');
		
		var trObj = $(e.currentTarget).parents("tr")
		console.log('trObj', trObj);
		var ca = {};
		ca.ounit=e.currentTarget.getAttribute("ca.ounit");
		ca.runit=e.currentTarget.getAttribute("ca.runit");
		var us = {};
		us.ounit=e.currentTarget.getAttribute("us.ounit");
		us.runit=e.currentTarget.getAttribute("us.runit");
		var caJson = JSON.stringify(ca);
		var usJson = JSON.stringify(us);
		localStorage.setItem('customerName', e.currentTarget.getAttribute("name"));
		localStorage.setItem('ca', caJson);
		localStorage.setItem('us', usJson);
		var tdObj = $(e.currentTarget).parents("tr").children("td");
		localStorage.setItem('vendorName', tdObj.eq(5).text());
		x_admin_show('单价展示', './show-unit.html', 550, 300);
        //layer.close(index);
        
    })
	
	$('body').on('click', '.editRouting', function(e) {	
		//删除localstorerage value
		localStorage.removeItem('id');
		localStorage.removeItem('type');
		localStorage.removeItem('countryName');
                localStorage.removeItem('opName');
		localStorage.removeItem('countryCode');
		localStorage.removeItem('vendor');
		localStorage.removeItem('contentKeywordid');
		localStorage.removeItem('ratio');
		localStorage.removeItem('priority');
		localStorage.removeItem('sender');
		localStorage.removeItem('customerName');
		localStorage.removeItem('dc');
		localStorage.removeItem('countries');
		localStorage.removeItem('ossid');
		localStorage.removeItem('rssid');
		localStorage.removeItem('dcunit');
		localStorage.removeItem('customerunit');
		localStorage.removeItem('priceList');
	
		localStorage.setItem('id', e.currentTarget.id);
		var trObj = $(e.currentTarget).parents("tr")
		console.log('trObj', trObj);
		localStorage.setItem('customerName', e.currentTarget.getAttribute("name"));
		localStorage.setItem('ossid', e.currentTarget.getAttribute("ossid"));
		var tdObj = $(e.currentTarget).parents("tr").children("td");
      localStorage.setItem('type', tdObj.eq(2).text());
      localStorage.setItem('countryName', tdObj.eq(3).text());
      localStorage.setItem('countryCode', tdObj.eq(4).text());
      localStorage.setItem('opName', tdObj.eq(5).text());
	  localStorage.setItem('customerunit', tdObj.eq(6).text());
      localStorage.setItem('vendor', tdObj.eq(7).text());
	  localStorage.setItem('rssid', tdObj.eq(8).text());
	  localStorage.setItem('dcunit', tdObj.eq(9).text());
      localStorage.setItem('ratio', tdObj.eq(11).text());
	  localStorage.setItem('contentKeywordid', tdObj.eq(12).text());
	  localStorage.setItem('priority', tdObj.eq(10).text());
      localStorage.setItem('sender', tdObj.eq(13).text());
	  var priceListJson = JSON.stringify(priceList);
		localStorage.setItem('priceList', priceListJson);
	  var dcJson = JSON.stringify(dc); 
	  localStorage.setItem('dc', dcJson);
	  var countriesJson = JSON.stringify(countries);
	  localStorage.setItem('countries', countriesJson);
	  x_admin_show('修改路由', './update-routing.html', 500, 600);
        //layer.close(index);
        
    })
	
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
                url: globalHost +'/api/v1/admin/oprouting/delete',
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
