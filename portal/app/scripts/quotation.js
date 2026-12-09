layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4',
	soulTable: 'soulTable',
    tableChild: 'tableChild',
    tableMerge: 'tableMerge',
    tableFilter: 'tableFilter'
});


layui.use(['laydate', 'formSelects', 'laypage', 'form', 'table', 'soulTable', 'upload'], function() {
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
                        $("#customer").append('<option value='+res.data.customer[i].ssid+'>'+res.data.customer[i].customerName+'</option>');					
                    }; 
					$("#dc").append('<option value=></option>');
                    for (var i = 0; i < res.data.dc.length; i++) { 
                        $("#dc").append('<option value='+res.data.dc[i].ssid+'>'+res.data.dc[i].customerName+'</option>');					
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
	
	
	 
		upload.render({
			url: globalHost +'/api/v1/admin/quotation/upload'
			,elem: '#file' //指定原始元素，默认直接查找class="layui-upload-file"
			,method: 'post' //上传接口的http类型
			,accept: 'file'
			,before: function(obj){ //obj参数包含的信息，跟 choose回调完全一致，可参见上文。
				layer.load(); //上传loading
			}
			,done: function(res, index, upload){
				layer.closeAll('loading'); //关闭loading
				layer.alert('上传报价成功', {time:2000}, function (index){
						//layer.close(index);                        
				})
				getQuotationList(searchParams);
			}
			,error: function(index, upload){
				layer.closeAll('loading'); //关闭loading
				layer.alert('上传报价失败', {time:2000}, function (index){
						//layer.close(index);                        
				})
				getQuotationList(searchParams);
			}
		});
	
    var $eleBtn1 = $("#downloadtemplate");		
	$eleBtn1.click(function(){  
            window.open("http://47.56.44.131:11730//download/quotation.csv");  
    });
	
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
        getQuotationList(searchParams);
        return false;
    });

    function getQuotationList(searchParams) {
        var url = globalHost +'/api/v1/admin/quotation/list?';
		var customer = searchParams.customer;
		var dc = searchParams.dc;
        $.ajax({
            type: 'POST',
            url: url,
			data: JSON.stringify(searchParams),
            dataType: 'json',
            headers: {
                'Content-Type': 'application/json;charset=utf-8',
                'Authorization': localStorage.getItem('token')
            },
            success: function(res) {
                if (res.code === 200) {
                    userAppendTrs(res.data);
                }

            },
            error: function(err) {
                layer.alert('数据获取异常', {
                    icon: 0
                })
				userAppendTrs(res.data);
            }
			
        })
    }

    function userAppendTrs(records) {
       table.render({
        elem: '#currentTableId'
        ,height: 800
        ,page: false
		,data: records,
		toolbar: '#toolbarDemo',
		defaultToolbar: ['filter', 'exports', 'print', {
			title: '提示',
			layEvent: 'LAYTABLE_TIPS',
			icon: 'layui-icon-tips'
		}]
        ,cols: [[ 
            {type: 'checkbox', fixed: 'left'},		
            {field: 'id', merge: true, title: 'id', hide:true},
			{field: 'customer', merge: true, title: '客户', width:150},
			{field: 'cid', merge: true, title: 'customerId',hide:true},
			{field: 'sn', merge: true, title: '国家缩写', width:80},
			{field: 'countryCode', merge: true, title: '国家码', width:80},
			{field: 'prefix', merge: true, title: 'prefix',hide:true, width:100},
			{field: 'price', merge: true, title: '价格', width:100},            
			{field: 'vendor', title: '通道', width:150},
			{field: 'vid', title: 'vendorId',hide:true, width:100},			
			{field: 'cost', title: '成本', width:100},            
            {field: 'ratio', title: '比例', width:100},
			{field: 'margin', title: '利润', width:100},
			{fixed: 'right', title:'操作', toolbar: '#currentTableBar', width:100}
            
        ]]
        ,done: function () {
            tableMerge.render(this)
        }
    }); 
    }
	
	function deleteQuotation(delData) {
        var url = globalHost +'/api/v1/admin/quotation/delete?';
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
					getQuotationList(searchParams);
                }
            },
            error: function(err) {
                layer.alert('数据获取异常', {
                    icon: 0
                })
				getQuotationList(searchParams);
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
				    deleteQuotation(idMap);
                    layer.close(index);
					
                });
            }
        });
});
