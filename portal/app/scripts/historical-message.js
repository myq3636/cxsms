layui.use('laypage', function() {

    var laypage = layui.laypage;
    var pageParams = {
        curr: 1,
        limit: 10
    };

    getList(pageParams);

    function getList(pageParams) {
        var url = globalHost + '/api/v1/admin/message/querylist?pageIndex=' + pageParams.curr + '&pageSize=' + pageParams.limit;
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
                            elem: 'pages',
                            count: res.data.total,
                            first: '首页',
                            last: '末页',
                            curr: pageParams.curr,
                            limit: 10,
                            limits: [10, 20, 30, 40, 50],
                            jump: function(obj, first) {
                                pageParams = obj;

                                console.log(obj)
                                if (!first) {
                                    $('#tbody').empty();
                                    getList(obj)
                                } else {
                                    appendTrs(res.data.records);
                                }
                            }
                        });

                    } else {
                        $('.not-message').css('display', 'table-cell');
                    }

                }
            },
            error: function(err) {
                layer.alert('请求失败', {
                    icon: 2
                })
            }
        })
    }

    function appendTrs(messages) {
        var trs = '';
        $('#tbody').empty();
        for (var i = 0; i < messages.length; i++) {
            trs += '<tr id=' + messages[i].id + '>' +
                '<td>' + (Number(i) + 1) + '</td>' +
                '<td>' + messages[i].filename + '</td>' +
                '<td title=' + messages[i].content + '><p style=\'display: -webkit-box;-webkit-box-orient: vertical;-webkit-line-clamp: 3;overflow: hidden;width:300px;\'>' + messages[i].content + '</p></td>' +
                '<td>' + messages[i].batch + '</td>' +
                '<td>' + messages[i].fileLines + '</td>' +
				'<td>' + messages[i].inSendCount + '</td>' +
                '<td>' + messages[i].inSuccessCount + '</td>' +
				'<td>' + messages[i].inFailedCount + '</td>' + 
                '<td>' + messages[i].consume + '</td>' +				
                '<td>' + messages[i].startDateTime + '</td>' +				
                '</tr>'
        }
        $('#tbody').append(trs);
    }

    $('body').on('click', '.deleteMessage', function(e) {
        layer.confirm('确认要删除消息吗？', function(index) {
            //捉到所有被选中的，发异步进行删除
            $.ajax({
                type: 'POST',
                url: globalHost + '/api/v1/admin/message/delete',
                dataType: 'json',
                headers: {
                    'Content-Type': 'application/json;charset=utf-8',
                    'Authorization': localStorage.getItem('token')
                },
                data: JSON.stringify({ messageId: e.currentTarget.id }),
                success: function(res) {
                    if (res.code === 200) {
                        layer.msg('删除成功', {
                            icon: 1
                        });
                        getList(pageParams);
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
});

function deleteMssage(id) {


}
