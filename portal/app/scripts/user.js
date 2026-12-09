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
        done: function(value) {
            searchParams.startTime = value;
        }
    });
    laydate.render({
        elem: '#end',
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
        getUsers(params);
        return false;
    });

    layui.formSelects.on('select4', function(id, vals, val, isAdd, isDisabled) {
        searchParams.isRegister = val.value;
    });

    getGroupLists();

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
            { 'name': 'In_SUBMIT', 'value': 'In_SUBMIT' },
            { 'name': 'OUT_SUBMIT', 'value': 'OUT_SUBMIT' },
			{ 'name': 'IN_DELI_REP', 'value': 'IN_DELI_REP' },
			{ 'name': 'OUT_DELI_REP', 'value': 'OUT_DELI_REP' },
            { 'name': '所有', 'value':  ''}
        ]
    });

    getUsers({});

    function getUsers(pageParams) {
        var url = globalHost +'/api/v1/admin/user/infoList?';
        if (searchParams.startTime && searchParams.endTime) {
            url += 'startTime=' + (new Date(searchParams.startTime).valueOf()).toString() + '&endTime=' + (new Date(searchParams.endTime).valueOf()).toString();
            if (searchParams.isRegister) {
                url += '&cdrType=' + searchParams.isRegister;
            }
            if (searchParams.groupIds) {
                url += '&statusCode=' + searchParams.groupIds;
            }
        }
        if (searchParams.reciptAddress) {
                url += '&reciptAddress=' + searchParams.reciptAddress;
        }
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
                        layout: ['limit', 'prev', 'page', 'next'],
                        limit: pageParams.limit,
                        limits: [10, 30, 50, 100],
                        jump: function(obj, first) {
                            currentPageParams = obj;
                            console.log(obj)
                            if (!first) {
                                getUsers(obj);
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

    function userAppendTrs(usersInfo) {
        var trs = '';
        $('.user-list').empty();
        for (var i = 0; i < usersInfo.length; i++) {
            trs += '<tr>' +
                '<td>' + (Number(i) + 1) + '</td>' +
                '<td>' + usersInfo[i].msgID + '</td>' +
                '<td>' + usersInfo[i].statusCode + '</td>' +
                '<td>' + usersInfo[i].cDRType + '</td>' +
                '<td>' + usersInfo[i].dateIn + '</td>' +
				'<td>' + usersInfo[i].rSsID + '</td>' +
				'<td>' + usersInfo[i].oSsID + '</td>' +
				'<td>' + usersInfo[i].recipientAddresses + '</td>' +
                '</tr>'
        }
        $('.user-list').append(trs);
        if (!usersInfo.length) {
            $('.user-list').append('<tr><td colspan="7" class="not-user"">暂无消息</td></tr>');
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
                            getUsers(currentPageParams);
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


    /*用户-分组*/
    $('.group').click(function() {
        var selectedIds = '';
        var selectedUsers = '';
        var checkStatus = table.checkStatus('users');
        console.log('searchParamssearchParams', searchParams, checkStatus.data)
        if (checkStatus.data.length) {
            for (var i = 0; i < checkStatus.data.length; i++) {
                if (i === checkStatus.data.length - 1) {
                    selectedUsers += checkStatus.data[i].username;
                    for (var j = 0; j < records.length; j++) {
                        if (records[j].username === checkStatus.data[i].username) {
                            selectedIds += records[j].id;
                        }
                    }
                } else {
                    selectedUsers += checkStatus.data[i].username + '， ';
                    for (var j = 0; j < records.length; j++) {
                        if (records[j].username === checkStatus.data[i].username) {
                            selectedIds += records[j].id + ',';
                        }
                    }
                }
            }
            localStorage.setItem('selectedIds', selectedIds);
            localStorage.setItem('selectedUsers', selectedUsers);
            localStorage.removeItem('searchParams');
            layer.confirm('确认要进行分组吗？', function(index) {
                x_admin_show('分组', './user-group.html', 600, 500);
                layer.close(index);
            })
        } else if (searchParams.startTime && searchParams.endTime) {
            localStorage.setItem('searchParams', JSON.stringify(searchParams));
            localStorage.removeItem('selectedIds');
            localStorage.removeItem('selectedUsers');
            layer.confirm('确认要进行分组吗？', function(index) {
                x_admin_show('分组', './user-group.html', 600, 500);
                layer.close(index);
            })
        } else {
            layer.msg('无查询条件也未勾选用户!', {
                icon: 0,
                time: 2000
            })
            return;
        }

    });

    $('.reset').click(function() {
        searchParams = {};
        getUsers({});
    })

    $('.export-users').click(function() {
        var url = 'http://47.244.51.143:8080/api/v1/admin/user/excel?';
        if (searchParams.startTime && searchParams.endTime) {
            url += 'startTime=' + (new Date(searchParams.startTime).valueOf()).toString() + '&endTime=' + (new Date(searchParams.endTime).valueOf()).toString();
            if (searchParams.isRegister) {
                url += '&isRegister=' + searchParams.isRegister;
            }
            if (searchParams.groupIds) {
                url += '&groupIds=' + searchParams.groupIds;
            }
        }

        $.ajax({
            type: 'POST',
            url: url,
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res) {
                    console.log('ressss', res)
                    let url = JSON.parse(res);
                    var xhr = new XMLHttpRequest();
                    xhr.open('GET', url, true);
                    xhr.responseType = "blob"; // 返回类型blob  blob 存储着大量的二进制数据
                    xhr.setRequestHeader('Authorization', localStorage.getItem('token'))
                    xhr.onload = function() {
                        console.log(xhr)
                        if (this.status === 200) {
                            var blob = this.response;
                            var reader = new FileReader();
                            reader.readAsDataURL(blob); // 转换为base64，可以直接放入a标签href
                            reader.onload = function(e) {
                                var a = document.createElement("a"); // 转换完成，创建一个a标签用于下载
                                a.download = "user.xlsx";
                                a.href = e.target.result;
                                $("body").append(a); // 修复firefox中无法触发click
                                a.click();
                                $(a).remove();
                            };
                        }
                    }
                    xhr.send(); // 发送ajax请求
                } else {
                    layer.msg('用户不存在！', {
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
                $('.export-users').attr({ 'disabled': false });
            }
        })
    })
});
