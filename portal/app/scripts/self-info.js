layui.use(['upload', 'form'], function() {
    var upload = layui.upload,
        form = layui.form,
        imgBase64;
    var titleImg = $('body');
    console.log('titledddd', titleImg);

    // 执行实例
    var uploadInst = upload.render({
        elem: '#upload', //绑定元素
        auto: false,
        bindAction: 'save',
        choose: function(res) {
            res.preview(function(index, file, result) {
                $('#titleImg').attr('src', result); //图片链接（base64）
                imgBase64 = result;
            });
        },
        done: function(res) {
            //上传完毕回调
        },
        error: function() {
            //请求异常回调
        }
    });

    getInfo();

    function getInfo() {
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/admin/info',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                // 'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                console.log('fffffff', res, form);
                if (res.code === 200) {
                    if (res.data.adminInfo.imgBase64) {
                        $('#titleImg').attr('src', res.data.adminInfo.imgBase64);
                    }
                    $('#username').text(res.data.adminInfo.username);
                    $('#descrption').text(res.data.adminInfo.descrption);                    
                    $('#L_phone').val(res.data.adminInfo.phoneNumber);
                    $('#L_nickname').val(res.data.adminInfo.nickname);
                } else {
                    layer.msg(res.message, {
                        icon: 2
                    });
                }
            },
            error: function(err) {
                layer.msg('请求失败！', {
                    icon: 1
                });
            }
        })
    }

    //自定义验证规则
    form.verify({
        pass: function(val) {
            if (val && !new RegExp(/(.+){6,12}$/).test(val)) {
                return '密码必须6到12位';
            }
        },
        repass: function(value) {
            if ($('#pass').val() && $('#pass').val() != $('#L_repass').val()) {
                return '两次密码不一致';
            }
        }
    });

    //监听提交
    form.on('submit(update)', function(data) {
        data.field.imgBase64 = imgBase64;
        if (!data.field.password) {
            delete data.field.password;
        }
        $.ajax({
            type: 'POST',
            url: 'http://localhost:8081/api/v1/admin/admin/save',
            data: JSON.stringify(data.field),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    layer.alert('修改成功', {
                        icon: 1
                    })
                    var index = parent.layer.getFrameIndex(window.name); //先得到当前iframe层的索引
                    parent.layer.close(index);
                    window.parent.location.reload();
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
