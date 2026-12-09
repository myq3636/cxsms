layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['laydate', 'formSelects', 'laypage', 'form', 'table'], function() {
    var laydate = layui.laydate;
    var laypage = layui.laypage;
    var formSelects = layui.formSelects;
    var form = layui.form;
    var table = layui.table;
    var searchParams = {};
    var currentPageParams = {};
    var records;
    laydate.render({
        elem: '#start',
		min: -2,
		max: 0,
        done: function(value) {
            searchParams.startTime = value;
        }
    });
    laydate.render({
        elem: '#end',
		min: -2,
		max: 0,
        done: function(value) {
            searchParams.endTime = value;
        }
    });



    form.on('submit(search)', function(data) {
        searchParams = data.field;
        var params;
        if (currentPageParams.limit) {
            currentPageParams.curr = 1;
            params = currentPageParams;
        } else {
            params = {};
        }
        getCdrs(params);
        return false;
    });

    layui.formSelects.on('select4', function(val) {
		console.log('formSelects', val)
        searchParams.isRegister = val.value;
    });

    //getGroupLists();

    function getGroupLists() {
        $.ajax({
            type: 'GET',
            url: globalHost +'/api/v1/admin/code/list',
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    var arr = [{ name: 'all', value: -1 }];
                    for (var i = 0; i < res.data.codes.length; i++) {
                        arr.push({
                            'name': res.data.codes[i],
                            'value': res.data.codes[i]
                        })
                    }
                    formSelects.data('select2', 'local', {
                        arr: arr
                    });
                }
            },
            error: function(err) {
                layer.alert('code获取失败', {
                    icon: 2
                })
            }
        })
    }

    layui.formSelects.on('select2', function(id, vals, val, isAdd, isDisabled) {
        console.log('id, vals, val, isAdd, isDisabled', id, vals, val, isAdd, isDisabled)
        if (isAdd) {
            vals.push(val);
        } else {
            var index;
            for (var i = 0; i < vals.length; i++) {
                if (vals[i].value === val.value) {
                    index = i;
                    break;
                }
            }
            vals.splice(index, 1);
        }
        if (vals.length) {
            searchParams.groupIds = '';
            for (var i = 0; i < vals.length; i++) {
                if (i === vals.length - 1) {
                    searchParams.groupIds += val.value;
                } else {
                    searchParams.groupIds += val.value + ',';
                }
            }
        }

        var isNot = false;
        for (var i = 0; i < vals.length; i++) {
            if ((vals[i].value === -1 && isAdd || val.value === -1 && isAdd) || (vals[i].value === 'all' && isAdd || val.value === 'all' && isAdd)) {
                isNot = true;
                isAdd = [];
                break;
            }
        }
        if (isNot) {
            return false;
        }
    });

    formSelects.data('select4', 'local', {
        arr: [
            { 'name': '成功', 'value': '2' },
            { 'name': '失败', 'value': '1' },
			{ 'name': '未知', 'value': '0' },
            { 'name': '所有', 'value':  ''}
        ]
    });

    getCdrs({});

    function getCdrs(pageParams) {
        var url = globalHost +'/api/v1/admin/sms/dailyReport?';
        if (searchParams.startTime && searchParams.endTime) {
            url += 'startTime=' + (new Date(searchParams.startTime).valueOf()).toString() + '&endTime=' + (new Date(searchParams.endTime).valueOf()).toString();                                               
        }
        console.log('pageParamspageParams', pageParams)
        if (pageParams.curr) {
            if (url.indexOf('&') !== -1) {
                url += '&pageIndex=' + pageParams.curr + '&pageSize=' + pageParams.limit;
            } else {
                url += 'pageIndex=' + pageParams.curr + '&pageSize=' + pageParams.limit;
            }
        }
        $.ajax({
            type: 'GET',
            url: url,
            timeout : 3000000,
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    records = res.data.records;
                    //执行一个laypage实例
                    laypage.render({
                        elem: 'test1',
                        count: res.data.total,
                        first: '首页',
                        last: '末页',
                        curr: pageParams.curr,
                        layout: ['limit', 'prev', 'page', 'next', 'count'],
                        limit: pageParams.limit,
                        limits: [10, 30, 50, 100],
                        jump: function(obj, first) {
                            currentPageParams = obj;                            
                            if (!first) {
                                getCdrs(obj);
                            } else {
                                userAppendTrs(res.data.records);
                            }
                        }
                    });

                } else {
                    $('.user-list').append('<tr><td colspan="7" class="not-user"">暂无数据</td></tr>');
                }

            },
            error: function(err) {
                layer.alert('status获取失败', {
                    icon: 0
                })
            }
        })
    }

    function userAppendTrs(cdr) {
        var trs = '';
        $('.user-list').empty();
        for (var i = 0; i < cdr.length; i++) {
            trs += '<tr>' +
                '<td>' + (Number(i) + 1) + '</td>' +
                '<td>' + cdr[i].startTime + '</td>' +
                '<td>' + cdr[i].customerName + '</td>' +
                '<td>' + cdr[i].fileLines + '</td>' +
				'<td>' + cdr[i].inSuccessCount + '</td>' +
				'<td>' + cdr[i].inFailedCount + '</td>' +				
                '</tr>'
        }
        $('.user-list').append(trs);
        if (!cdr.length) {
            $('.user-list').append('<tr><td colspan="7" class="not-user"">暂无数据</td></tr>');
        }
    }

    $('body').on('click', '.showInfo', function(e) {
        var currentRecord;
        for (var i = 0; i < records.length; i++) {
            if ((records[i].id).toString() === e.currentTarget.id) {
                currentRecord = records[i];
                break;
            }
        }
        localStorage.setItem('currentRecord', JSON.stringify(currentRecord));
        x_admin_show('饼图展示', 'user-ui.html');
    })

    $('body').on('click', '.member_reset', function(e) {
        console.log('eeee', e)
        layer.confirm('确认要重置该用户密码吗？', function(index) {
            layer.close(index);
            var currentRecord;
            for (var i = 0; i < records.length; i++) {
                if ((records[i].id).toString() === e.currentTarget.id) {
                    currentRecord = records[i];
                    break;
                }
            }
            layer.prompt({
                title: '请输入用户新密码',
                formType: 0, //输入框类型，支持0（文本）默认1（密码）2（多行文本）
                value: currentRecord.password, //初始时的值，默认空字符
            }, function(value, inde, elem) {
                var url = 'http://47.244.51.143:8080/api/v1/admin/user/updatePwd?userId=' + e.currentTarget.id + '&password=' + value;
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
                            layer.msg('已重置!', {
                                icon: 1,
                                time: 1000
                            });
                            console.log('pageParamspageParams', currentPageParams)
                            getCdrs(currentPageParams);
                            layer.close(inde);
                        } else {
                            layer.msg(res.data.message, {
                                icon: 0,
                                time: 1000
                            });
                        }
                    },
                    error: function(err) {
                        layer.msg('发送失败！', {
                            icon: 0,
                            time: 1000
                        });
                    }
                })
            })
        });
    })

	
	$(".export-users").click(function() {
        var e = globalHost + "/api/v1/admin/user/excel?";
         if (searchParams.startTime && searchParams.endTime) {
            e += 'startTime=' + (new Date(searchParams.startTime).valueOf()).toString() + '&endTime=' + (new Date(searchParams.endTime).valueOf()).toString();
            e += '&statusCode=' + searchParams.isRegister;
        }
        $.ajax({
            type: "POST",
            url: e,
            headers: {
                "Content-Type": "application/json;charset=utf-8",
                Authorization: localStorage.getItem("token")
            },
            success: function(e) {
                if (e) {
                    var t = JSON.parse(e)
                      , a = new XMLHttpRequest;
                    a.open("GET", t, !0),
                    a.responseType = "blob",
                    a.setRequestHeader("Authorization", localStorage.getItem("token")),
                    a.onload = function() {
                        if (200 === this.status) {
                            var e = this.response
                              , t = new FileReader;
                            t.readAsDataURL(e),
                            t.onload = function(e) {
                                var t = document.createElement("a");
                                t.download = "user.xlsx",
                                t.href = e.target.result,
                                $("body").append(t),
                                t.click(),
                                $(t).remove()
                            }
                        }
                    }
                    ,
                    a.send()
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
                }),
                $(".export-users").attr({
                    disabled: !1
                })
            }
        })
    })
});
