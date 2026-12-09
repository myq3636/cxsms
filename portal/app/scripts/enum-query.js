layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['upload','laydate', 'formSelects', 'laypage', 'form', 'table'], function() {
    var laydate = layui.laydate;
    var laypage = layui.laypage;
    var formSelects = layui.formSelects;
    var form = layui.form;
    var table = layui.table;
    var searchParams = {};
    var currentPageParams = {};
    var records;

     var upload = layui.upload;
        var ajaxbg = $('#background,#progressBar');
        //执行实例
    var uploadInst = upload.render({
        elem: '#upload', //绑定元素
        accept: 'file',
        auto: false,
        bindAction: 'upload-button',
    });

    form.on('select(sendType)', function(data) {
       if(data.value == '1'){
                        $("#queryType").val("1")
                }else{
                        $("#queryType").val("0")
                } 
    });

    form.on('submit(search)', function(data) {
            $.ajax({
                    type: 'POST',
                    url: globalHost +'/api/v1/admin/enum/query',
                    data:  new FormData($('#uploadForm')[0]),
                    headers: {
                        'Authorization': localStorage.getItem('token')
                    },
                                        processData: false,
                                        contentType: false,
                    success: function(res) {
                        if (res.code === 200) {
                          records = res.data;
                                userAppendTrs(res.data);
                        }else {
                           $('.user-list').append('<tr><td colspan="7" class="not-user"">暂无数据</td></tr>');
                                        userAppendTrs(res.data);
                        }
                    },
                    error: function(err) {
                        layer.alert('发送失败', {
                            icon: 2
                        })
                    }
                })

        return false;
    });

    function userAppendTrs(cdr) {
        var trs = '';
        $('.user-list').empty();
        for (var i = 0; i < cdr.length; i++) {
            trs += '<tr>' +
                '<td>' + (Number(i) + 1) + '</td>' +
                '<td>' + cdr[i].number + '</td>' +
                '<td>' + cdr[i].country + '</td>' +
                '<td>' + cdr[i].operator + '</td>' +
                '<td>' + cdr[i].queryMethod + '</td>' +
                '<td>' + cdr[i].queryTime + '</td>' +
                '</tr>'
        }
        $('.user-list').append(trs);
        if (!cdr.length) {
            $('.user-list').append('<tr><td colspan="7" class="not-user"">暂无数据</td></tr>');
        }
    }

});
