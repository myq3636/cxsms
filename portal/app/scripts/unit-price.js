layui.use(['laypage'], function() {
    var laypage = layui.laypage;
    var pageParams = {
        curr: 1,
        limit: 10
    };

    getUnitList(pageParams);

    function getUnitList(pageParams) {
        var url = globalHost +'/api/v1/admin/unit/showlist';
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
                    if (res.data){
                      if (res.data) {
                        $('.not-message').css('display', 'none');
                        AdminAppendTrs(res.data);
                      } else {
                        $('.not-message').css('display', 'table-cell');
                      }
                    }else {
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

    function AdminAppendTrs(unitPrice) {
        var trs = '';
        $('.unit-body').empty();
        for (var i = 0; i < unitPrice.length; i++) {
            trs += '<tr id=' + unitPrice[i].id + '>' +
                '<td>' + (Number(i) + 1) + '</td>' +
                '<td>' + unitPrice[i].username + '</td>' +
                '<td>' + unitPrice[i].countryCode + '</td>' +
                '<td>' + unitPrice[i].unitPrice + '</td>' +
                '<td>' + unitPrice[i].ssid + '</td>' +
                '<td>' + unitPrice[i].customerName + '</td>' +
                '<td>' + unitPrice[i].way + '</td>' +
                '<td><a title="添加" href="javascript:;" ><i id="' + unitPrice[i].id + '" class="layui-icon addunit" style="margin-left: 10px;">&#xe61f;</i></a>'+
				'<a title="编辑"><i id="' + unitPrice[i].id + '" class="layui-icon editunit" style="margin-left: 10px;">&#xe642;</i></a>'+
				'<a title="删除"><i id="' + unitPrice[i].id + '" class="layui-icon deleteunit" style="margin-left: 10px;">&#xe640;</i></a>'+
				'</td>' +
                '</tr>'
        }
        $('.unit-body').append(trs);
    }
	
	  $('body').on('click', '.addunit', function(e) {
	    var tdObj = $(e.currentTarget).parents("tr").children("td");
      localStorage.setItem('upid', 0);
      localStorage.setItem('upusername', tdObj.eq(1).text());
      localStorage.setItem('upcountryCode', "");
      localStorage.setItem('upunitPrice', "");
      localStorage.setItem('upssid', tdObj.eq(4).text());
      localStorage.setItem('upcustomerName', tdObj.eq(5).text());
      localStorage.setItem('upway', tdObj.eq(6).text());
      x_admin_show('添加单价', './update-unit.html', 600, 500);
          //layer.close(index);

      }
    )

    $('body').on('click', '.editunit', function(e) {
      var tdObj = $(e.currentTarget).parents("tr").children("td");
      localStorage.setItem('upid', e.currentTarget.id);
      localStorage.setItem('upusername', tdObj.eq(1).text());
      localStorage.setItem('upcountryCode', tdObj.eq(2).text());
      localStorage.setItem('upunitPrice', tdObj.eq(3).text());
      localStorage.setItem('upssid', tdObj.eq(4).text());
      localStorage.setItem('upcustomerName', tdObj.eq(5).text());
      localStorage.setItem('upway', tdObj.eq(6).text());
        x_admin_show('编辑单价', './update-unit.html', 600, 500);
        //layer.close(index);

      }
    )

    $('body').on('click', '.deleteunit', function(e) {
        layer.confirm('确认删除该单价吗？', function(index) {
            //捉到所有被选中的，发异步进行删除
            $.ajax({
                type: 'POST',
                url: globalHost +'/api/v1/admin/unit/delete',
                dataType: 'json',
                headers: {
                    'Content-Type': 'application/json;charset=utf-8',
                    'Authorization': localStorage.getItem('token')
                },
                data: JSON.stringify({ id: e.currentTarget.id }),
                success: function(res) {
                    if (res.code === 200) {
                        layer.msg('删除成功', {
                            icon: 1
                        });
                        getUnitList(pageParams);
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
