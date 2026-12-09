layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['layer','table', 'formSelects','form'], function() {
    var form = layui.form;
    var formSelects = layui.formSelects;
    var username = localStorage.getItem('id');    
    $('.selectusername').text(username);
	$('.username').html('<input class="layui-input username" style="display:none;" lay-verify="required" name="username" id="username" value="'+username+'";">');
    form.on('submit(pushBalance)', function(data) {
        
		var request = data.field;
		console.log('request', request);
        layer.confirm('确认充值吗？', function(index) {
            var url = globalHost +'/api/v1/admin/admin/credit?';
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
                        layer.alert('充值成功', {
                            icon: 1
                        })
                    } else {
                        layer.alert(res.data.message, {
                            icon: 1
                        })
                    }

                },
                error: function(err) {
                    layer.alert('发送失败', {
                        icon: 0
                    })
                }
            })
            layer.close(index);
        })
        return false;
    });

})