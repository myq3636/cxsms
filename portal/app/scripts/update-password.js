layui.use(['form'], function() {
    var form = layui.form;
    var data = {
        username: getQueryString('username'),
        verificationCode: getQueryString('shortcode'),
        userType: getQueryString('userType')
    };

    $('#username').text(data.username);

    function getQueryString(name) {
        var reg = new RegExp('(^|&)' + name + '=([^&]*)(&|$)', 'i');
        var r = window.location.search.substr(1).match(reg);
        if (r != null)
            return decodeURI(r[2]);
        return null;
    }
    //自定义验证规则
    form.verify({
        pass: function(val) {
            if (val && !new RegExp(/(.+){6,12}$/).test(val)) {
                return '密码必须6到12位';
            }
            if (!val) {
                return '请输入新密码';
            }
        },
        repass: function(value) {
            if ($('#L_pass').val() && $('#L_pass').val() != $('#repass').val()) {
                return '两次密码不一致';
            }
        }
    });

    //监听提交
    form.on('submit(update)', function(data) {
        data.newPassword = data.field.newPassword;
        $.ajax({
            type: 'POST',
            url: globalHost +'/api/v1/admin/admin/resetpwd',
            data: JSON.stringify(data),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8'
            },
            success: function(res) {
                if (res.code === 200) {
                    layer.alert('修改成功', {
                        icon: 1
                    })
                } else {
                    layer.alert(res.message, {
                        icon: 2
                    })
                }
            },
            error: function(err) {
                layer.alert('修改失败', {
                    icon: 2
                })
            }
        })
        return false;
    });
});