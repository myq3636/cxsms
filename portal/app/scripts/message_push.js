layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});

layui.use(['upload','layer', 'laydate', 'formSelects', 'form'], function() {

    var form = layui.form;
    var upload = layui.upload;
	var formSelects = layui.formSelects;
	var ajaxbg = $('#background,#progressBar');    
        //执行实例
    var uploadInst = upload.render({
        elem: '#upload', //绑定元素
        accept: 'file',        
        auto: false,
        bindAction: 'upload-button',
    });

     

	layui.laydate.render({
        elem: '#startTime',
		type: 'datetime',
		trigger: 'click',
        done: function(value) {
			console.log(value)
        }
    });

    var initialSite = $('#site').val();
        getCustomers(initialSite);

        // When user selects a Site, reload customers and channels for that site
        form.on('select(site)', function(data) {
                var siteVal = data.value;
                getCustomers(siteVal);
                return false;
        });
    function getCustomers(site) {
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/customer/list',
            data: { site: site },
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    $("#customer").empty().append('<option value=></option>');
                    for (var i = 0; i < res.data.customer.length; i++) {
                        $("#customer").append('<option value='+res.data.customer[i].ssid+'>'+res.data.customer[i].customerName+'</option>');
                    };
                                        $("#dc").empty().append('<option value=></option>');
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

	formSelects.data('sendType', 'local', {
        arr: [
            { 'name': 'send', 'value': '立即发送' },
            { 'name': 'delaysend', 'value': '定时发送' }
        ]
    });
	form.on('select(sendType)', function(data) {
        console.log('form log'+data.value)	
        if(data.value == '1'){
			$("#startDiv").show()
		}else{
			$("#startDiv").hide()
		}
    });
    form.on('submit(pushMessage)', function(data) {
        layer.confirm('确认发送吗？', function(index) {          
            $.ajax({
                    type: 'POST',
                    url: globalHost +'/api/v1/admin/message/send',
                    data: new FormData($('#uploadForm')[0]),
                    headers: {                       
                        'Authorization': localStorage.getItem('token')
                    },
					processData: false,
					contentType: false,
                    success: function(res) {
                        if (res.code === 200) {
                            layer.msg('提交成功，正在发送', {
                                icon: 1,
                                time: 1000
                            });
                        } else {
                            layer.alert(res.message, {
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
                //发异步删除数据

        });
        return false;
    });   

    var $eleBtn1 = $("#downloadtemplate");		
	$eleBtn1.click(function(){  
            window.open("http://47.56.44.131:11730/download/sample.csv");  
        });
});

function inputblur(msg){
		var str = msg.value;
		console.log(str)
        var realLength = 0, len = str.length, charCode = -1, isdouble=1;
        for ( var i = 0; i < len; i++) {
            charCode = str.charCodeAt(i);
            if (charCode >= 0 && charCode <= 255)
				;
            else
                isdouble = 2;
			    break;
        }
		var count =1;
        if(isdouble == 1){
			if(len > 160){
				count = Math.ceil(len/153);
			}
		}else if(isdouble == 2){
			if(len > 70){
				count = Math.ceil(len/67);
			}
		}
		console.log(len+'：'+count)
        $("#msglen").html(len);
        $("#msgcount").html(count);		
	};
