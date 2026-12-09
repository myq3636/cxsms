layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['table', 'formSelects'], function() {
    var form = layui.form;
    var formSelects = layui.formSelects;
    var selectedIds = localStorage.getItem('selectedIds');
    var selectedUsers = localStorage.getItem('selectedUsers');
    var searchParams = JSON.parse(localStorage.getItem('searchParams'));
    if (selectedIds) {
        $('.selected-users').text(selectedUsers);
    }

    getGroupLists();

    function getGroupLists() {
        console.log(111111111111111)
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/group/list',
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
                            'value': res.data.groups[i].groupName
                        })
                    }
                    formSelects.data('select3', 'local', {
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

    form.on('submit(pushGroup)', function(data) {
        console.log('datadatadata', data.field)
        layer.confirm('确认要进行分组吗？', function(index) {
            var url = globalHost +'/api/v1/admin/user/group?';
            if (selectedIds) {
                url += 'userIds=' + selectedIds;
            } else {
                url += 'startTime=' + (new Date(searchParams.startTime).valueOf()).toString() + '&endTime=' + (new Date(searchParams.endTime).valueOf()).toString();
                if (searchParams.isRegister) {
                    url += '&isRegister=' + searchParams.isRegister;
                }
                if (searchParams.groupIds) {
                    url += '&groupIds=' + searchParams.groupIds;
                }
            }
            url += '&groupName=' + data.field.groupName;
            $.ajax({
                type: 'POST',
                url: url,
                dataType: 'json',
                headers: {
                    'Content-Type': 'application/json;charset=utf-8',
                    'Authorization': localStorage.getItem('token')
                },
                success: function(res) {
                    if (res.code === 200) {
                        layer.alert('分组成功', {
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