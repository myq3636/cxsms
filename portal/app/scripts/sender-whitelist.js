layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4',
    soulTable: 'soulTable',
    tableChild: 'tableChild',
    tableMerge: 'tableMerge',
    tableFilter: 'tableFilter'
});


layui.use(['upload','laydate', 'formSelects', 'laypage', 'form', 'table', 'soulTable', 'upload'], function() {
    var laydate = layui.laydate;
    var laypage = layui.laypage;
    var formSelects = layui.formSelects;
    var form = layui.form;
    var table = layui.table,
        tableMerge = layui.soulTable;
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

    getCustomers();
    getCountry();
    
    function getCustomers() {
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/customer/list',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    $("#customer").append('<option value=></option>');
                    $("#customer").append('<option value=-1>all</option>');
                    for (var i = 0; i < res.data.customer.length; i++) {
                        $("#customer").append('<option value='+res.data.customer[i].ssid+'>'+res.data.customer[i].customerName+'</option>');
                    };
                    for (var i = 0; i < res.data.dc.length; i++) {
                        $("#customer").append('<option value='+res.data.dc[i].ssid+'>'+res.data.dc[i].customerName+'</option>');
                    }
                                        form.render();
                }
            },
            error: function(err) {
                layer.alert('customer获取失败', {
                    icon: 2
                })
            }
        })
    }
    function getCountry() {
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/country/list',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    $("#country").append('<option value=></option>');
                    $("#country").append('<option value=all>all</option>');
                    for (var i = 0; i < res.data.country.length; i++) {
                        $("#country").append('<option value='+res.data.country[i].countryCode+'>'+res.data.country[i].name+'</option>');
                    }
                    countries = res.data.country;
                                        form.render();
                }
                   
                
            },
            error: function(err) {
                layer.alert('country获取失败', {
                    icon: 2
                })
            }
        })
    }
    layui.formSelects.on('action', function(val) {
                console.log('formSelects', val)
        searchParams.action = val.value;
    });
    formSelects.data('action', 'local', {
        arr: [
            { 'name': 'whitelist', 'value': 'wl' },
            { 'name': 'replace', 'value': 'rp' }
        ]
    });

    form.on('submit(search)', function(data) {
        getWhiteList(data.field);
        return false;
    });
     function getWhiteList(searchParams) {
            $.ajax({
                    type: 'POST',
                    url: globalHost +'/api/v1/admin/sender/whitelist/list',
                     data: JSON.stringify(searchParams),
                     dataType: 'json',
                     headers: {
                          'Content-Type': 'application/json;charset=utf-8',
                          'Authorization': localStorage.getItem('token')
                     },
                                        processData: false,
                                        contentType: false,
                    success: function(res) {
                        if (res.code === 200) {
                          records = res.data;
                                userAppendTrs(res.data);
                        }else {
                           $('.white-list').append('<tr><td colspan="5" class="not-user"">暂无数据</td></tr>');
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
    }

 form.on('submit(add)', function(data) {
            $.ajax({
                    type: 'POST',
                    url: globalHost +'/api/v1/admin/sender/whitelist/add',
                    data:  new FormData($('#uploadForm')[0]),
                    headers: {
                        'Authorization': localStorage.getItem('token')
                    },
                                        processData: false,
                                        contentType: false,
                    success: function(res) {
                        if (res.code === 200) {
                            getWhiteList(data.field)
                        }else{
                            layer.alert('添加失败', {
                            icon: 2
                           })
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

   var $eleBtn1 = $("#downloadtemplate");
        $eleBtn1.click(function(){
            window.open("https://gwhk.jxintelink.com:11731/download/white.xlsx");
        });

    function userAppendTrs(records) {
       table.render({
        elem: '#currentTableId'
        ,height: 800
        ,page: true
        ,limit: 30
        ,cellMinWidth:'auto'
                ,data: records,
                toolbar: '#toolbarDemo',
                defaultToolbar: ['filter', 'exports', 'print', {
                        title: '提示',
                        layEvent: 'LAYTABLE_TIPS',
                        icon: 'layui-icon-tips'
                }]
        ,cols: [[
            {type: 'checkbox', fixed: 'left'},
            {field: 'seq', title: '序号', type: 'numbers', width:'5%'},
            {field: 'id', title: 'id', hide:true},
                        {field: 'sender', title: 'sender', width:'15%'},
                        {field: 'action', title: 'action', width:'10%', templet: function(data){
                            if(data.action=='wl'){
                                return "whitelist";
                             }else if(data.action=='rp'){
                                return "replace";
                             }
                               } },
                        {field: 'rpsender', title: '替换sender', width:'15%'},
                        {field: 'country', title: '国家码前缀', width:'10%'},
                        {field: 'ssid', title: '客户ssid(-1=IMDA)', width:'10%'},
                        {field: 'comment', title: '备注', width:'15%'},
                        {field: 'createtime', title: '创建时间', width:'15%'},
                        {fixed: 'right', title:'操作', toolbar: '#currentTableBar', width:'10%'}

        ]]
        ,done: function () {
            tableMerge.render(this)
        }
    });
    }

    function deleteWhitelist(delData) {
        var url = globalHost +'/api/v1/admin/sender/whitelist/delete?';
        $.ajax({
            type: 'POST',
            url: url,
                        data: JSON.stringify(delData),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    layer.alert('删除数据成功', {time:2000}, function (index){
                                                //layer.close(index);
                                        })
                                        getWhiteList(searchParams);
                }
            },
            error: function(err) {
                layer.alert('数据获取异常', {
                    icon: 0
                })
                                getWhiteList(searchParams);
            }

        });
    }

        function exportRouting() {
        var e = globalHost + "/api/v1/admin/routing/download?";
         e += '&customer=' + searchParams.customer;

        $.ajax({
            type: "POST",
            url: e,
                        headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res!=null) {
                    var url = res.slice(1,-1);
                                    window.open(url);
                } else
                    layer.msg("数据不存在！", {
                        icon: 0,
                        time: 1e3
                    })
            },
            error: function(e) {
                layer.msg("导出失败！", {
                    icon: 0,
                    time: 1e3
                })

            }
        })
    }

        // 监听搜索操作
        form.on('submit(data-search-btn)', function (data) {
            var result = JSON.stringify(data.field);
            layer.alert(result, {
                title: '最终的搜索信息'
            });

            //执行搜索重载
            table.reload('currentTableId', {
                page: {
                    curr: 1
                }
                , where: {
                    searchParams: result
                }
            }, 'data');

            return false;
        });

        /**
         * toolbar监听事件
         */
        table.on('toolbar(currentTableFilter)', function (obj) {
            if (obj.event === 'add') {  // 监听添加操作
                var index = layer.open({
                    title: '添加报价',
                    type: 2,
                    shade: 0.2,
                    maxmin:true,
                    shadeClose: true,
                    area: ['100%', '100%'],
                    content: '../html/quotation-add.html',
                });

            } else if (obj.event === 'delete') {  // 监听删除操作
                var checkStatus = table.checkStatus('currentTableId')
                    , data = checkStatus.data;
                                //var delData = JSON.stringify(data);
                //layer.alert(delData);
                                var ids="";
                                for(var i=0,l=data.length;i<l;i++){
                                        for(var key in data[i]){
                                                if(key == 'id'){
                                                        ids = ids+data[i][key]+",";
                                                        break;
                                                }
                                        }
                                }
                                var idMap = new Object();
                                idMap.id=ids;
                                deleteQuotation(idMap);
            }else if (obj.event === 'export') {  // 导出路由文件
                exportRouting();
            }
        });

        //监听表格复选框选择
        table.on('checkbox(currentTableFilter)', function (obj) {
            console.log(obj)
        });

        table.on('tool(currentTableFilter)', function (obj) {
            var data = obj.data;
            if (obj.event === 'edit') {
                var index = layer.open({
                    title: '编辑用户',
                    type: 2,
                    shade: 0.2,
                    maxmin:true,
                    shadeClose: true,
                    area: ['100%', '100%'],
                    content: '../page/table/edit.html',
                });
                $(window).on("resize", function () {
                    layer.full(index);
                });
                return false;
            } else if (obj.event === 'delete') {
                layer.confirm('真的删除行么', function (index) {
                    var data = obj.data;
                                        var idMap = new Object();
                                    idMap.id=data.id;
                                    deleteWhitelist(idMap);
                    layer.close(index);

                });
            }
        });

});
