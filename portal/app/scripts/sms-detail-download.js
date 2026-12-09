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
         type: 'datetime',
                min: -31,
                max: 1,
        done: function(value) {
            searchParams.startTime = value;
        }
    });
    laydate.render({
        elem: '#end',
         type: 'datetime',
                min: -31,
                max: 1,
        done: function(value) {
            searchParams.endTime = value;
        }
    });

        form.on('submit(search)', function(data) {
                console.log(data.field);
        searchParams = data.field;
        getMonitor(searchParams);
        return false;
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
                    for (var i = 0; i < res.data.customer.length; i++) {
                        $("#ossid").append('<option value='+res.data.customer[i].ssid+'>'+res.data.customer[i].customerName+'</option>'); 
                    };
                                        $("#rssid").append('<option value=></option>');
                                        $("#rssid").append('<option value=0>all</option>');
                    for (var i = 0; i < res.data.dc.length; i++) {
                        $("#rssid").append('<option value='+res.data.dc[i].ssid+'>'+res.data.dc[i].customerName+'</option>');             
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
                    var arr = [{ name: 'all', value: -1 }];
                    $("#country").append('<option value=></option>');
                    for (var i = 0; i < res.data.country.length; i++) {
                        $("#country").append('<option value='+res.data.country[i].sn+'>'+res.data.country[i].name+'</option>');           
                    }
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

    form.on('submit(search)', function(data) {
        searchParams = data.field;
                downloadFile(searchParams);
                return false;
    });

        function downloadFile(searchParams) {
        var e = globalHost + "/api/v1/admin/detailcdrbycondition/download?";
                if (searchParams.startTime && searchParams.endTime) {
            e += 'startTime=' + searchParams.startTime + '&endTime=' + searchParams.endTime;
            e += '&ossid=' + searchParams.ossid+'&rssid=' + searchParams.rssid;
            e += '&toCountry=' + searchParams.country+'&outsubmitcode=' + searchParams.outsubmitcode;
            e += '&outdrcode=' + searchParams.outdrcode+'&indrcode=' + searchParams.indrcode;
            e += '&comment=' + searchParams.comment;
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
                                t.download = "sms_detail.zip",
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
    }
})

