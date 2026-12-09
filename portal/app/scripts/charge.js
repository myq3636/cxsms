layui.use('laypage', function() {

    var laypage = layui.laypage;
    var pageParams = {
        curr: 1,
        limit: 10
    };

    getList(pageParams);

    function getList(pageParams) {
        var url = globalHost + '/api/v1/admin/user/charge?pageIndex=' + pageParams.curr + '&pageSize=' + pageParams.limit;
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
                '<td>' + messages[i].charge_money + '</td>' +
                '<td>' + messages[i].timemark + '</td>' +                				
                '</tr>'
        }
        $('#tbody').append(trs);
    }
});

function deleteMssage(id) {


}
