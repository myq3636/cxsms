layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});

layui.use(['formSelects', 'form'], function() {
    var formSelects = layui.formSelects;
    var form = layui.form;

    getGroupLists();

    function getGroupLists() {
        $.ajax({
            type: 'GET',
            url: 'http://47.244.51.143:8080/api/v1/admin/group/list',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    var arr = [];
                    for (var i = 0; i < res.data.groups.length; i++) {
                        arr.push({
                            'name': res.data.groups[i].groupName,
                            'value': res.data.groups[i].id
                        })
                    }
                    formSelects.data('select13', 'local', {
                        arr: arr
                    });
                }
            },
            error: function(err) {
                layer.alert('组别获取失败', {
                    icon: 2
                })
            }
        })
    }

    form.on('submit(cancel)', function(data) {
        console.log('daaa', data.field)
        layer.confirm('确认要取消分组吗？', function(index) {
            $.ajax({
                type: 'POST',
                url: 'http://47.244.51.143:8080/api/v1/admin/group/delete',
                dataType: 'json',
                headers: {
                    'Content-Type': 'application/json;charset=utf-8',
                    'Authorization': localStorage.getItem('token')
                },
                data: JSON.stringify(data.field),
                success: function(res) {
                    if (res.code === 200) {
                        layer.alert('取消分组成功', {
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
    })
})