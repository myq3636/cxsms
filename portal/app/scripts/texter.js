layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['laydate', 'formSelects', 'laypage', 'form'], function() {
    var laydate = layui.laydate;
    var laypage = layui.laypage;
    var formSelects = layui.formSelects;
    var form = layui.form;
    var searchParams = {};
    var currentPageParams = {};
    var records;
	var selectCustomer;
	getCountry();
	//form.on('select(country)', function(data){   
     //   getCountry();
	//	});

	form.on('submit(test)', function(data) {
		console.log(data.field);
        searchParams = data.field;
        texterTest();
        return false;
    });
    
	
    form.on('submit(result)', function(data) {
		console.log(data.field);
        searchParams = data.field;
        var params;
        if (currentPageParams.limit) {
            currentPageParams.curr = 1;
            params = currentPageParams;
        } else {
            params = {};
        }
        getTexterResult(params);
        return false;
    });
	
	
	function getCountry() {
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/texter/operator/list',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {                    
                    $("#country").append('<option value=></option>');
                    for (var i = 0; i < res.data.length; i++) { 
                        $("#country").append('<option value='+res.data[i].mccmnc+'>'+res.data[i].info+'</option>');					
                    }                   					
					form.render();
                }
            },
            error: function(err) {
                layer.alert('mccmnc获取失败', {
                    icon: 2
                })
            }
        })
    }

    function getTexterResult(pageParams) {
        var url = globalHost +'/api/v1/admin/texter/test/result?';
		var param="";
        if (searchParams.msgkey) {
            param += 'msgKey='+searchParams.msgkey+"&"	
        }
		if (pageParams.curr) {
            param += 'pageIndex=' + pageParams.curr + '&pageSize=' + pageParams.limit;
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
                    laypage.render({
                        elem: 'test1',
                        count: res.data.total,
                        first: '首页',
                        last: '末页',
                        curr: pageParams.curr,
                        layout: ['limit', 'prev', 'page', 'next', 'count'],
                        limit: 10,
                        limits: [10, 30, 50, 100],
                        jump: function(obj, first) {
                            currentPageParams = obj;                            
                            if (!first) {
                                getTexterResult(obj);
                            } else {
                                userAppendTrs(res.data.records);
                            }
                        }
                    });                  

                } else {
					$('.msg-list').empty();
                    $('.msg-list').append('<tr><td colspan="6" class="not-user"">暂无数据</td></tr>');
                }               
            },
            error: function(err) {
                layer.alert('submit获取失败', {
                    icon: 0
                })
            }
        });
		
    };
	
	function texterTest() {
        var url = globalHost +'/api/v1/admin/texter/test?';
		var param="";
        if (searchParams.country) {
            param += 'mccmnc='+searchParams.country+"&"	
        }
		if (searchParams.duration) {
            param += 'duration='+searchParams.duration	
        }else{
			param += 'duration=5'
		}
				
        $.ajax({
            type: 'POST',
            url: url+param,
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
				$('.test-list').empty();
                if (res.code === 200) {
                    testAppendTrs(res.data);                
                } else {                    
					$('.test-list').append('<tr><td colspan="5" class="not-user"">暂无数据</td></tr>');
                }               
            },
            error: function(err) {
                layer.alert('submit获取失败', {
                    icon: 0
                })
            }
        });
		
    };
	
	function testAppendTrs(cdr) {
        var trs = '';
        if (!cdr) {
            $('.test-list').append('<tr><td colspan="5" class="not-user"">暂无测试号码</td></tr>');
        }else{
			 trs += '<tr>' +
                '<td>1</td>' +
				'<td>' + cdr.messageKey + '</td>' +
                '<td>' + cdr.msisdn + '</td>' +
                '<td>' + cdr.preferredAlphaNumericSender + '</td>' +
                '<td>' + cdr.preferredNumericSender + '</td>' +											
                '</tr>'
			$('.test-list').append(trs);
		}
    }
	
	function userAppendTrs(cdr) {
        var trs = '';
        $('.msg-list').empty();
        for (var i = 0; i < cdr.length; i++) {
            trs += '<tr>' +
                '<td>' + (Number(i) + 1) + '</td>' +
				'<td>' + cdr[i].messageKey + '</td>' +
                '<td>' + cdr[i].msisdn + '</td>' +
                '<td>' + cdr[i].content + '</td>' +
                '<td>' + cdr[i].statusCode + '</td>' +
				'<td>' + cdr[i].timemarkDate + '</td>' +
				'<td>' + cdr[i].expirdTimeDate + '</td>' +
				'<td>' + cdr[i].resultReceivedDateTime + '</td>' +								
                '</tr>'
        }
        $('.msg-list').append(trs);
        if (!cdr.length) {
            $('.msg-list').append('<tr><td colspan="6" class="not-user"">暂无数据</td></tr>');
        }
    }
   
});