layui.config({
    base: '../scripts/' 
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['layer','table', 'formSelects','form'], function() {
    var form = layui.form;
    var formSelects = layui.formSelects;
	
    var id = localStorage.getItem('id');
    var type = localStorage.getItem('type');
    var countryName = localStorage.getItem('countryName');
    var countryCode = localStorage.getItem('countryCode');
    var opName = localStorage.getItem('opName');
    var vendor = localStorage.getItem('vendor');
    var contentKeywordid = localStorage.getItem('contentKeywordid');
    var ratio = localStorage.getItem('ratio');
    var priority = localStorage.getItem('priority'); 
	var sender = localStorage.getItem('sender');
	var customerName = localStorage.getItem('customerName');
	var dcJson = localStorage.getItem('dc');
	var countriesJson = localStorage.getItem('countries');
	var ossid = localStorage.getItem('ossid');
	var rssid = localStorage.getItem('rssid');
	var dcunit = localStorage.getItem('dcunit');
	var customerunit = localStorage.getItem('customerunit');
	var countries = JSON.parse(countriesJson);
	var priceListJson = localStorage.getItem('priceList');
	var priceList = JSON.parse(priceListJson);
	var dc = JSON.parse(dcJson);
	var countryOption="";
	var types = ["号码路由", "sender路由", "内容关键字路由", "国家码路由", "备份sender路由", "备份内容关键字路由", "备份国家码路由", "备份sender路由1", "备份内容关键字路由1", "备份国家码路由1", "备份sender路由2", "备份内容关键字路由2", "备份国家码路由2", "备份sender路由3", "备份内容关键字路由3", "备份国家码路由3", "备份sender路由4", "备份内容关键字路由4", "备份国家码路由4", "备份sender路由5", "备份内容关键字路由5", "备份国家码路由5"];
	var customerprice = 0;
	var dcprice=0;
	for (var i = 0; i <22 ; i++) { 		
        if(type == types[i]){			
			$("#type").append('<option value='+i+' selected = "selected">'+types[i]+'</option>');			
		}else{
			$("#type").append('<option value='+i+'>'+types[i]+'</option>');
		}		
	}
	$("#countryCode").append('<option value=""></option>');
	for (var i = 0; i < countries.length; i++) { 		
        if(countryName == countries[i].name){			
			$("#countryCode").append('<option value='+countries[i].sn+' selected = "selected">'+countries[i].name+'</option>');			
                for(var t=0; t<countries[i].opList.length; t++){
                   if(opName=countries[i].opList[t].operatorShortName){
                      $("#opId").append("<option value=\""+countries[i].opList[t].id+"\">"+countries[i].opList[t].operatorShortName+"</option>");
                  }
                 }
		}else{
			$("#countryCode").append('<option value='+countries[i].sn+'>'+countries[i].name+'</option>');
		}		
	}
	$("#rssid").append('<option value=""></option>');
	for (var i = 0; i < dc.length; i++) { 		
        if(vendor == dc[i].customerName){			
			$("#rssid").append('<option value='+dc[i].ssid+' selected = "selected">'+dc[i].customerName+'</option>');			
		}else{
			$("#rssid").append('<option value='+dc[i].ssid+'>'+dc[i].customerName+'</option>');
		}		
	}
    	
	form.render();
    $('.type').val(type);
	$('.countryCode').val(countryCode);
	//$('.vendor').val(vendor);
	$('.contentKeywordid').val(contentKeywordid);
	$('.ratio').val(ratio);
    $('.priority').val(priority);
	$('.sender').val(sender);
	$('.dcunit').val(dcunit);
	$('.customerunit').val(customerunit);
	$('.customerName').text(customerName);
    $('.customer').html('<input class="layui-input customerName" style="display:none;" ' +
                              'lay-verify="required" name="customerName" id="customerName" value="'+customerName+'";">' +'<input class="layui-input ossid" style="display:none;" ' +
                              'lay-verify="required" name="ossid" id="ossid" value="'+ossid+'";">'+						  
                      '<input class="layui-input id" style="display:none;" ' +
                              'lay-verify="required" name="id" id="id" value="'+id+'";">');
	form.on('select(countryCode)', function (data) {
		var rssid = $("#rssid option:selected").val();
		var cc = data.value;
		var priceCount = 0;
		var customerPrice = 0;
		var dcprice=0;
		console.log('country select value', rssid);
		for(var t = 0; t < priceList.length; t++){				
			if(ossid == priceList[t].ssid 
				 && priceList[t].countryCode ==cc){
					 customerPrice = priceList[t].unitPrice;
					 priceCount++;
				 }
				 
			if(rssid == priceList[t].ssid 
				 && priceList[t].countryCode ==cc){
					 dcprice = priceList[t].unitPrice;					 
					 priceCount++;
				 }
			if(priceCount == 2){
				break;
			}
		}
		$('.customerunit').val(customerPrice);	
        $('.dcunit').val(dcprice);		
        form.render();
    });
	
	form.on('select(rssid)', function (data) {
		var cc = $("#countryCode option:selected").val();
		var rssid = data.value;
		var dcprice=0;
		console.log('country select value', rssid);
		for(var t = 0; t < priceList.length; t++){				
			if(rssid == priceList[t].ssid 
				 && priceList[t].countryCode ==cc){
					 dcprice = priceList[t].unitPrice;
					 break;
				 }
		}
        $('.dcunit').val(dcprice);		
        form.render();
    });
	
    form.on('submit(pushRouting)', function(data) {        
		var request = data.field;
		console.log('request', request);
        layer.confirm('确认提交吗？客户通道单价比是'+request.customerunit+':'+request.dcunit, function(index) {
            var url = globalHost +'/api/v1/admin/oprouting/edit?';
            $.ajax({
                type: 'POST',
                url: url,
				data: JSON.stringify(request),
                dataType: 'json',
                headers: {
                    'Content-Type': 'application/json;charset=utf-8',
                    'Authorization': localStorage.getItem('token')
                },
                success: function(res) {
                    if (res.code === 200) {
                        layer.alert("提交成功", {icon: 1},function () { 
							  // 获得frame索引 
							  var index = parent.layer.getFrameIndex(window.name); 
							  //关闭当前frame 
							   parent.layer.close(index); 
							  });
                    } else {
                        //layer.alert(res.message, {
                        //    icon: 1
                        //})
						layer.alert(res.message, {icon: 1},function () { 
							  // 获得frame索引 
							  var index = parent.layer.getFrameIndex(window.name); 
							  //刷新主页面
							   parent.layui.table.reload('dataTable');
							  //关闭当前frame 
							   parent.layer.close(index); 
							  });
                    }

                },
                error: function(err) {
					 layer.alert("提交失败", {icon: 1},function () { 
                  // 获得frame索引 
                  var index = parent.layer.getFrameIndex(window.name); 
                  //关闭当前frame 
                   parent.layer.close(index); 
                  });
                }
            })
			
            //layer.close(index);
        })		 
        return false;
    });

})
