layui.use(['upload', 'table', 'laypage', 'form'], function() {
    var upload = layui.upload;
    var laypage = layui.laypage;
    var form = layui.form;
    var fileObj;
    var pageParams = {
        curr: 1,
        limit: 10
    };
    
    getVersion(pageParams);

    function getVersion(pageParams) {
        var url = globalHost +'/api/v1/admin/version/querylist?pageIndex=' + pageParams.curr + '&pageSize=' + pageParams.limit;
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
                    if (res.data.list.length) {
                        $('.not-message').css('display', 'none');
                        laypage.render({
                            elem: 'versionPages',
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
                                    getVersion(obj);
                                } else {
                                    VersionAppendTrs(res.data.list);
                                }
                            }
                        });

                    } else {
                        $('.not-message').css('display', 'table-cell');
                    }

                }
            },
            error: function(err) {
                layer.alert('消息获取失败', {
                    icon: 2
                })
            }
        })
    }

    function VersionAppendTrs(info) {
        var trs = '';
        $('.version-body').empty();
        for (var i = 0; i < info.length; i++) {
            trs += '<tr>'+
                '<td>' + (Number(i) + 1) + '</td>' +
                '<td>' + info[i].direction + '</td>' +
                '<td>' + info[i].ssid + '</td>' +
                '<td>' + info[i].statusCode + '</td>' +
                '<td>' + info[i].count + '</td>' +
				'<td>' + info[i].rate + '</td>' +
                '</tr>'
        }
        $('.version-body').append(trs);
    }   
});
