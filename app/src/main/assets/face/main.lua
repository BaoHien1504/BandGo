-- Mặt đồng hồ "Chỉ Dẫn": hiện ảnh chỉ dẫn (336x480) và giờ nhỏ ở góc phải banner.
-- App điện thoại tạo lại mặt này cho mỗi ngã rẽ, mỗi lần một mã mặt và tên ảnh mới
-- (band giữ ảnh cũ trong bộ nhớ đệm nếu trùng tên).
local TURN_FILE = "__TURN_PNG__"
local lvgl = require("lvgl")

local fsRoot = SCRIPT_PATH or "/"
local function imgPath(src)
    return fsRoot .. src
end

local root = lvgl.Object(nil, {
    w = lvgl.HOR_RES(),
    h = lvgl.VER_RES(),
    bg_color = 0xF3EFE6,
    bg_opa = lvgl.OPA(100),
    border_width = 0,
    pad_all = 0,
})
root:clear_flag(lvgl.FLAG.SCROLLABLE)
root:add_flag(lvgl.FLAG.EVENT_BUBBLE)

local test = miwear_apps_available

-- Ảnh ngã rẽ: thử lvgl Image trước, nếu không có thì dùng widget Pointer đứng yên (cách mẫu Compass của 9 Pro dùng).
local shown = false
local okImg, hasImage = pcall(function() return root.Image ~= nil end)
if okImg and hasImage then
    shown = pcall(function()
        local img = root:Image { src = imgPath(TURN_FILE) }
        img:set { x = 0, y = 0 }
    end)
end
if not shown then
    pcall(function()
        local widgets = debug.getregistry()["widgets"].__index
        local p = widgets.Pointer(root, {
            x = 0,
            y = 0,
            pivot = { x = 168, y = 240 },
            value = 0,
            src = imgPath(TURN_FILE),
        })
        p:set { range = { angleStart = 0, angleRange = 3600, valueStart = 0, valueRange = 360 } }
    end)
end

-- Giờ hiện tại cỡ lớn ở thanh dưới bên trái (cập nhật mỗi 10 giây).
-- Phông "MiSans-Regular" là phông đã chạy được trên band; thử cỡ lớn trước,
-- tạo nhãn lỗi thì lùi dần về cỡ nhỏ, cuối cùng là phông mặc định.
local clock = nil
local function makeClock(font, y)
    local opts = {
        x = 30,
        y = y,
        w = 140,
        text = os.date("%H:%M"),
        text_color = '#202124',
    }
    if font then opts.text_font = font end
    return lvgl.Label(root, opts)
end
for _, sz in ipairs({ 32, 28, 24, 17 }) do
    local okF, f = pcall(lvgl.Font, "MiSans-Regular", sz)
    if okF and f then
        local okL, c = pcall(makeClock, f, 450 - math.floor(sz / 2))
        if okL and c then clock = c; break end
    end
end
if not clock then
    local okL, c = pcall(makeClock, nil, 440)
    if okL then clock = c end
end

local function tick()
    if clock then
        pcall(function() clock:set { text = os.date("%H:%M") } end)
    end
end

local timer = nil
pcall(function()
    timer = lvgl.Timer { period = 10000, cb = function(t) tick() end }
end)

pageOnPause = function()
    if timer then timer:pause() end
end

pageOnResume = function()
    tick()
    if timer then timer:resume() end
end
