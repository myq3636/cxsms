layui.config({
    base: '../scripts/' //此处路径请自行处理, 可以使用绝对路径
}).extend({
    formSelects: 'formSelects-v4',
        soulTable: 'soulTable',
    tableChild: 'tableChild',
    tableMerge: 'tableMerge',
    tableFilter: 'tableFilter'
});


layui.use(['laydate', 'formSelects', 'laypage', 'table', 'soulTable','form'], function() {
    var laydate = layui.laydate;
    var laypage = layui.laypage;
    var formSelects = layui.formSelects;
    var form = layui.form;
    var searchParams = {};
    var currentPageParams = {};
    var records;
        var selectCustomer;
        var table = layui.table,
            tableMerge = layui.soulTable;

    var m_c_time = localStorage.getItem('m_c_time');
    var m_c_customer = localStorage.getItem('m_c_customer');
    var m_c_country = localStorage.getItem('m_c_country');
    var m_c_dc = localStorage.getItem('m_c_dc');

    getMonitor(searchParams)
    function getMonitor(pageParams) {
        var param='';
        if (m_c_customer) {
            param += 'customerId='+m_c_customer
        }else{
                        param += 'customerId=0'
                }
                if (m_c_country) {
                param += '&country=' + m_c_country;
                }else{
                        param += '&country=0'
                }
                if (m_c_dc) {
                        param += '&dc=' + m_c_dc;
                }else{
                        param += '&dc=0'
                }
                if (m_c_time) {
                        param += '&startTime=' + encodeURIComponent(m_c_time);
                }else{
                        param += '&period=6h'
                }


         url = globalHost +'/api/v1/admin/chart/monitorPeerPointVolumnSum?';
                $.ajax({
                        type: 'GET',
                        url: url+param,
                        dataType: 'json',
                        headers: {
                                'Content-Type': 'application/json;charset=utf-8',
                                'Authorization': localStorage.getItem('token')
                        },
                        success: function(res) {
                                if (res.code === 200) {
                                        if(res.data != null){
                                                records = res.data;
                                                monitorPeerVolumnSum(records);
                                        }
                                }

                        },
                        error: function(err) {
                                layer.alert('PeerVolume获取失败', {
                                        icon: 0
                                })
                        }
                })


    };


   function monitorPeerVolumnSum(records) {
       table.render({
        elem: '#currentTableId'
        ,height: 800
        ,page: false
        ,limit: Number.MAX_VALUE
                ,data: records
        ,cols: [[
            {field: 'countryName', merge: true, title: '国家名', width:200},
                        {field: 'customer', merge: true, title: '客户', width:150},
                        {field: 'vendor', title: '通道', width:150},
                        {field: 'insubmitNum', title: 'InSubmit总数',width:150},
            {field: 'ossid', title: '客户id',hide:true, width:100},
            {field: 'rssid', title: '通道id',hide:true, width:100},
            {field: 'sn', title: '国家缩写',hide:true, width:100},

        ]]
        ,done: function () {
            tableMerge.render(this)
        }
    })
    };


   window.reloadView = function () {
          window.location.reload();
      }


});
