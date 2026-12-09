layui.config({
    base: '../scripts/' 
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['layer','table', 'formSelects','form'], function() {
    var form = layui.form;
    var formSelects = layui.formSelects;
	
    var id = localStorage.getItem('id');
    var countryCode = localStorage.getItem('countryCode');
    var vendor = localStorage.getItem('vendor');
	var customerName = localStorage.getItem('customerName');
	var dcJson = localStorage.getItem('dc');
	var countriesJson = localStorage.getItem('countries');
	var ossid = localStorage.getItem('ossid');
	var rssid = localStorage.getItem('rssid');
	var countries = JSON.parse(countriesJson);
	var dc = JSON.parse(dcJson);
	var countryOption="";
	$("#countryCode").append('<option value=""></option>');
	$("#rssid").append('<option value=""></option>');
	for (var i = 0; i < dc.length; i++) { 		
        if(vendor == dc[i].customerName){			
			$("#rssid").append('<option value='+dc[i].ssid+' selected = "selected">'+dc[i].customerName+'</option>');			
		}else{
			$("#rssid").append('<option value='+dc[i].ssid+'>'+dc[i].customerName+'</option>');
		}		
	}
    	
	form.render();
	$('.countryCode').text(countryCode);
	$('.customerName').text(customerName);
    $('.customer').html('<input class="layui-input customerName" style="display:none;" ' +
                              'lay-verify="required" name="customerName" id="customerName" value="'+customerName+'";">' +'<input class="layui-input ossid" style="display:none;" ' +
                              'lay-verify="required" name="ossid" id="ossid" value="'+ossid+'";">'+						  
                      '<input class="layui-input id" style="display:none;" ' +
                              'lay-verify="required" name="id" id="id" value="'+id+'";">');
	
    form.on('submit(pushRouting)', function(data) {        
		var request = data.field;
		console.log('request', request);
            var url = globalHost +'/api/v1/admin/oprouting/num/edit?';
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
        
        return false;
    });

})
