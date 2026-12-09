layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});

layui.use(['layer','table', 'formSelects','form', 'upload'], function() {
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
    var upload = layui.upload;
        var ajaxbg = $('#background,#progressBar');
        //执行实例
    var uploadInst = upload.render({
        elem: '#upload', //绑定元素
        accept: 'file',
        auto: false,
        bindAction: 'upload-button',
    });
    var countryOPMap = new Map();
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
            $.ajax({
                    type: 'POST',
                    url: globalHost +'/api/v1/admin/oprouting/num/add',
                    data:  new FormData($('#uploadForm')[0]),
                    headers: {
                        'Authorization': localStorage.getItem('token')
                    },
                                        processData: false,
                                        contentType: false,
                    success: function(res) {
                        if (res.code === 200) {
                            getRoutings(data.field)
                        }else{
                            layer.alert('添加失败', {
                            icon: 2
                           })
                        }
                    },
                    error: function(err) {
                        layer.alert('发送失败', {
                            icon: 2
                        })
                    }
                })

        return false;
    });

   form.on('submit(del)', function(data) {
            $.ajax({
                    type: 'POST',
                    url: globalHost +'/api/v1/admin/oprouting/num/del',
                    data:  new FormData($('#uploadForm')[0]),
                    headers: {
                        'Authorization': localStorage.getItem('token')
                    },
                                        processData: false,
                                        contentType: false,
                    success: function(res) {
                        if (res.code === 200) {
                            getRoutings(data.field)
                        }else{
                            layer.alert('添加失败', {
                            icon: 2
                           })
                        }
                    },
                    error: function(err) {
                        layer.alert('发送失败', {
                            icon: 2
                        })
                    }
                })

        return false;
    });

    form.on('submit(active)', function(data) {
        activeRouting(data.field);
        return false;
    });

    function activeRouting(params) {
        $.ajax({
            type: 'Post',
            url: globalHost +'/api/v1/admin/oprouting/num/active',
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
                   getRoutings(params);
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
          optingstring+="<option value=\""+item.id+"\">"+item.operatorShortName+"</option>";
        });
        $("#opId").html('<option value=""></option>'+optingstring); 
        form.render('select');
    });


    function getRoutings(pageParams) {
        var url = globalHost +'/api/v1/admin/oprouting/num/showRouting?customer=' + pageParams.customer;
		if (pageParams.msisdn) {
            url += '&msisdn=' + pageParams.msisdn;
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
            trs += '<tr id=' + routingInfo[i].id + ' name='+routingInfo[i].customerName+'>';
				trs += '<td>' + (Number(i) + 1) + '</td>' +
                                 '<td>' + effectstatus + '</td>';
            trs +='<td title="'+routingInfo[i].countryCode+'" style="white-space: nowrap;text-overflow: clip;overflow: overlay; width:30%" >' + routingInfo[i].countryCode + '</td>' +

                '<td>' + routingInfo[i].vendor + '</td>' +
                '<td>' + routingInfo[i].rssid + '</td>' +
                '<td>'+
				'<a title="编辑"><i id="' + routingInfo[i].id + '" name="'+routingInfo[i].customerName+ '" ossid="'+routingInfo[i].ossid+'" class="layui-icon editRouting" >&#xe642;</i></a>'+
				'<a title="删除"><i id="' + routingInfo[i].id + '" name="'+routingInfo[i].customerName+'" class="layui-icon deleteRouting" >&#xe640;</i></a>'+
				'</td>' +
                '</tr>'
        }
        $('.admin-body').append(trs);
    }

	
	
	$('body').on('click', '.editRouting', function(e) {	
		//删除localstorerage value
		localStorage.removeItem('id');
		localStorage.removeItem('countryCode');
		localStorage.removeItem('vendor');
		localStorage.removeItem('sender');
		localStorage.removeItem('customerName');
		localStorage.removeItem('dc');
		localStorage.removeItem('countries');
		localStorage.removeItem('ossid');
		localStorage.removeItem('rssid');
	
		localStorage.setItem('id', e.currentTarget.id);
		var trObj = $(e.currentTarget).parents("tr")
		console.log('trObj', trObj);
		localStorage.setItem('customerName', e.currentTarget.getAttribute("name"));
		localStorage.setItem('ossid', e.currentTarget.getAttribute("ossid"));
		var tdObj = $(e.currentTarget).parents("tr").children("td");
      localStorage.setItem('countryCode', tdObj.eq(2).text());
      localStorage.setItem('vendor', tdObj.eq(3).text());
	  localStorage.setItem('rssid', tdObj.eq(4).text());
	  var dcJson = JSON.stringify(dc); 
	  localStorage.setItem('dc', dcJson);
	  var countriesJson = JSON.stringify(countries);
	  localStorage.setItem('countries', countriesJson);
	  x_admin_show('修改路由', './update-num-routing.html', 500, 600);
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
