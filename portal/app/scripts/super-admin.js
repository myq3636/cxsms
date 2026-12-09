layui.use(['laypage'], function() {
    var laypage = layui.laypage;
    var pageParams = {
        curr: 1,
        limit: 100
    };

    getAdminList(pageParams);

    function getAdminList(pageParams) {
        var url = globalHost +'/api/v1/admin/admin/showlist?pageIndex=' + pageParams.curr + '&pageSize=' + pageParams.limit;
        $.ajax({
            type: 'GET',
            url: url,
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    //执行一个laypage实例
                    if (res.data.records.length) {
                        $('.not-message').css('display', 'none');
                        laypage.render({
                            elem: 'adminPage',
                            count: res.data.total,
                            first: '首页',
                            last: '末页',
                            curr: pageParams.curr,
                            limit: 100,
                            limits: [10, 20, 30, 40, 50],
                            jump: function(obj, first) {
                                pageParams = obj;
                                console.log(obj)
                                if (!first) {
                                    getAdminList(obj);
                                } else {
                                    AdminAppendTrs(res.data.records);
                                }
                            }
                        });

                    } else {
                        $('.not-message').css('display', 'table-cell');
                    }

                } else {
                    layer.alert(res.message, {
                        icon: 2
                    })
                }
            },
            error: function(err) {
                layer.alert('组别获取失败', {
                    icon: 2
                })
            }
        })
    }

    function AdminAppendTrs(adminInfo) {
        var trs = '';
        $('.admin-body').empty();
        for (var i = 0; i < adminInfo.length; i++) {
            trs += '<tr id=' + adminInfo[i].id + '>' +
                '<td>' + (Number(i) + 1) + '</td>' +
                '<td>' + adminInfo[i].username + '</td>' +
                '<td>******</td>' +   // the password is no longer sent
                '<td>' + adminInfo[i].nickname + '</td>' +
                '<td>' + adminInfo[i].phoneNumber + '</td>' +
                '<td>' + adminInfo[i].credit + '</td>' +
                '<td>'+
				'<a title="编辑"><i id="' + adminInfo[i].username + '" class="layui-icon editAdmin" style="margin-left: 10px;">&#xe642;</i></a>'+
				'<a title="删除"><i id="' + adminInfo[i].username + '" class="layui-icon deleteAdmin" style="margin-left: 10px;">&#xe640;</i></a>'+
				'</td>' +
                '</tr>'
        }
        $('.admin-body').append(trs);
    }

    $('body').on('click', '.agreeAdmin', function(e) {
        layer.confirm('确认允许该管理员登录吗？', function(index) {
            //捉到所有被选中的，发异步进行删除
            $.ajax({
                type: 'POST',
                url: globalHost +'/api/v1/admin/admin/confirm',
                dataType: 'json',
                headers: {
                    'Content-Type': 'application/json;charset=utf-8',
                    'Authorization': localStorage.getItem('token')
                },
                data: JSON.stringify({ username: e.currentTarget.id }),
                success: function(res) {
                    if (res.code === 200) {
                        layer.msg('操作成功', {
                            icon: 1
                        });
                        getAdminList(pageParams);
                    } else {
                        layer.alert(res.message, {
                            icon: 2
                        })
                    }
                },
                error: function(err) {
                    layer.alert('操作失败', {
                        icon: 2
                    })
                }
            })
        });
    })
	
	$('body').on('click', '.editAdmin', function(e) {		
		localStorage.setItem('id', e.currentTarget.id);
        localStorage.setItem('credit', e.currentTarget.credit);
		x_admin_show('充值', './update-balance.html', 600, 500);
        //layer.close(index);
        
    })

    $('body').on('click', '.deleteAdmin', function(e) {
        layer.confirm('确认删除该管理员吗？', function(index) {
            //捉到所有被选中的，发异步进行删除
            $.ajax({
                type: 'POST',
                url: globalHost +'/api/v1/admin/admin/delete',
                dataType: 'json',
                headers: {
                    'Content-Type': 'application/json;charset=utf-8',
                    'Authorization': localStorage.getItem('token')
                },
                data: JSON.stringify({ username: e.currentTarget.id }),
                success: function(res) {
                    if (res.code === 200) {
                        layer.msg('删除成功', {
                            icon: 1
                        });
                        getAdminList(pageParams);
                    } else {
                        layer.alert(res.message, {
                            icon: 2
                        })
                    }
                },
                error: function(err) {
                    layer.alert('删除失败', {
                        icon: 2
                    })
                }
            })
        });
    })
})
