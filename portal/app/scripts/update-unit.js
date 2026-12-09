layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['layer','table', 'formSelects','form'], function() {
    var form = layui.form;
    var formSelects = layui.formSelects;
  var username = localStorage.getItem('upusername');
  console.log('username is:', username);
  var ssid = localStorage.getItem('upssid');
  var id = localStorage.getItem('upid');
  var countryCode = localStorage.getItem('upcountryCode');
  var unitPrice = localStorage.getItem('upunitPrice');
  var way = localStorage.getItem('upway');
  if(way === 'OUT'){
    $('#way option[value=OUT]').prop("selected", true);
    form.render('select');
  }

  $('.countryCode').val(countryCode);
  $('.unitPrice').val(unitPrice);
  $('.selectusername').text(username);
  $('.selectssid').text(ssid);
  $('.username').html('<input class="layui-input username" style="display:none;" ' +
                              'lay-verify="required" name="username" id="username" value="'+username+'";">' +
                      '<input class="layui-input ssid" style="display:none;" ' +
                              'lay-verify="required" name="ssid" id="ssid" value="'+ssid+'";">' +
                      '<input class="layui-input id" style="display:none;" ' +
                              'lay-verify="required" name="id" id="id" value="'+id+'";">');
    form.on('submit(pushBalance)', function(data) {
        
		var request = data.field;
		console.log('request', request);
        layer.confirm('确认修改吗？', function(index) {
            var url = globalHost +'/api/v1/admin/unit/save?';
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
                        layer.alert('修改单价成功', {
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
