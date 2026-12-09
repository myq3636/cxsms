function initData() {
    console.log('vvvvvvvvvvv', sessionStorage.getItem('token'))
    var nickname = getQueryString('nickname'),
        userType = localStorage.getItem('userType');
    $('#userName').text(nickname);
    if (userType === '1') {
        var li = '<li class="home">'+
                    '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>消息管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                    '</a>'+
                    '<ul class="sub-menu" style="display: block;">'+
                        '<li>'+
						'<a _href="./message-push.html">'+
							'<i class="iconfont">&#xe6a7;</i>'+
							'<cite>发送消息</cite>'+
						'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./historical-message.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./daily-report.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息统计查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./sms-cdr.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息详单查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./charge.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>充值记录查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./op-success.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>运营商级别成功率统计</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./province-success.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>省级别成功率统计</cite>'+
							'</a>'+
						'</li>'+
                    '</ul>'+
                '</li>'+
		            
		        '<li>' +
                      '<a _href="../html/super-admin.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>注册审批</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/unit-price.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>单价管理</cite>' +
                      '</a>' +
                  '</li>'+
				  '<li>' +
                      '<a _href="../html/routing.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>路由配置管理</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                        '<a _href="../html/welcome.html">' +
                        '<i class="iconfont">&#xe68e;</i>' +
                        '<cite>消息统计</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                        '<a _href="../html/user-list.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息状态管理</cite>' +
                        '</a>' +
                        '</li>'+
				  '<li>' +
                        '<a _href="../html/sms-logging.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息logging查询</cite>' +
                        '</a>' +
                        '</li>'+
                    '<li>' +
                    '<a _href="../html/sms-download.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息文件下载</cite>' +
                        '</a>' +
                        '</li>'+
					'<li>' +
                        '<a _href="../html/enum-query.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码归属地查询</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                        '<a _href="../html/version-control.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>成功率统计</cite>' +
                        '</a>' +
                        '</li>'+
					'<li>' +                       
                        '<a _href="../html/texter.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>Texter</cite>' +
                        '</a>' +
                        '</li>'+
					'<li>'+
							'<a _href="./monitor-system.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>系统cdr文件积压</cite>'+
							'</a>'+
						'</li>'+
					'<li>' +
                        '<a _href="../html/monitor-chart.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-mo.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>MO监控图表</cite>' +
                        '</a>' +
                        '</li>'
						
	    
        $('#nav').append(li);
		var wel = '<iframe tab-id="1" src="./message-push.html" frameborder="0" scrolling="yes" class="x-iframe"></iframe>'
		$('#welcome').append(wel);
    }
	if (userType === '0') {
        var li =   '<li class="home">'+
                    '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>消息管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                    '</a>'+
                    '<ul class="sub-menu" style="display: block;">'+
                        '<li>'+
						'<a _href="./message-push.html">'+
							'<i class="iconfont">&#xe6a7;</i>'+
							'<cite>发送消息</cite>'+
						'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./historical-message.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./daily-report.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息统计查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./sms-cdr.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息详单查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./charge.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>充值记录查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./op-success.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>运营商级别成功率统计</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./province-success.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>省级别成功率统计</cite>'+
							'</a>'+
						'</li>'+						
                    '</ul>'+
                '</li>'							    
        $('#nav').append(li);
		var wel = '<iframe tab-id="1" src="./message-push.html" frameborder="0" scrolling="yes" class="x-iframe"></iframe>'
		$('#welcome').append(wel);
    }
	
	if (userType === '2') {
        var li = '<li>'+
						'<a _href="./monitor-chart.html">'+
							'<i class="iconfont">&#xe6a7;</i>'+
							'<cite>监控图</cite>'+
						'</a>'+
					'</li>'+
                   '<li>' +
                        '<a _href="../html/monitor-chart-mo.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>MO监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                   '<li>' +
                        '<a _href="../html/texter.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>Texter</cite>' +
                        '</a>' +
                        '</li>'+ 
                  '<li>' +
                        '<a _href="../html/welcome.html">' +
                        '<i class="iconfont">&#xe68e;</i>' +
                        '<cite>消息统计</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                        '<a _href="../html/user-list.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息状态管理</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                  '<a _href="../html/sms-logging.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息logging查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sms-download.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息文件下载</cite>' +
                        '</a>' +
                        '</li>'+
					'<li>' +
                        '<a _href="../html/enum-query.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码归属地查询</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                        '<a _href="../html/version-control.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>成功率统计</cite>' +
                        '</a>' +
                        '</li>'					
        $('#nav').append(li);
		var wel = '<iframe tab-id="1" src="./monitor-chart.html" frameborder="0" scrolling="yes" class="x-iframe"></iframe>'
		$('#welcome').append(wel);
    }
	
}
initData();

function getQueryString(name) {
    var reg = new RegExp('(^|&)' + name + '=([^&]*)(&|$)', 'i');
    var r = window.location.search.substr(1).match(reg);
    if (r != null)
        return decodeURI(r[2]);
    return null;
}

function exitLaunch() {
    layer.confirm('确认退出系统吗？', function(index) {
        location.href = '../index.html';
        layer.msg('退出成功！', {
            icon: 1
        });
    });
}
