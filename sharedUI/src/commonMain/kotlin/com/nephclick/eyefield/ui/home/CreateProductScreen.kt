package com.nephclick.eyefield.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import kotlinx.coroutines.launch
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.Product
import io.github.jan.supabase.auth.auth
import com.nephclick.eyefield.utils.rememberCameraLauncher
import com.nephclick.eyefield.utils.rememberGalleryLauncher
import com.nephclick.eyefield.utils.compressImage
import com.nephclick.eyefield.utils.CurrencyConverter
import com.nephclick.eyefield.utils.R2Uploader
import coil3.compose.AsyncImage
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import eyefield.sharedui.generated.resources.*
import org.jetbrains.compose.resources.stringResource
/** A listing prepared by Endocard (from a photo or a description); the seller reviews and publishes it. */
data class ProductDraft(
    val name: String = "",
    val description: String = "",
    val price: String = "",
    val currency: String = "",
    val mainCategory: String = "",
    val subCategory: String = "",
    val imageUrls: List<String> = emptyList()
)

/** Main categories, also given to Endocard so its drafts land in a real category. */
val CASCADEA_MAIN_CATEGORIES = listOf(
    "House and equipment", "Electronique & Tech", "Fashion & Women Accessories", "Vehicle",
    "Art & Craft", "Real Estate", "Hardware", "Accomondation", "Services"
)

class CreateProductScreen(val productIdToEdit: String? = null, val draft: ProductDraft? = null) : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val coroutineScope = rememberCoroutineScope()

        var productName by remember { mutableStateOf("") }
        var productDescription by remember { mutableStateOf("") }
        val uploadedImages = remember { mutableStateListOf<String>() }
        var showDatePicker by remember { mutableStateOf(false) }
        var price by remember { mutableStateOf("") }
        var regularPrice by remember { mutableStateOf("") }
        var currency by remember { mutableStateOf("UGX") }
        val currencies = CurrencyConverter.supportedCurrencies
        val currencyFlags = CurrencyConverter.currencyFlags
        val currencyNames = CurrencyConverter.currencyNames
        var showCurrencyDropdown by remember { mutableStateOf(false) }
        var currencySearchQuery by remember { mutableStateOf("") }

        // Services & Rentals/Hire form state
        var serviceOfferingType by remember { mutableStateOf("On-Site Service / Trade") }
        var showOfferingTypeDropdown by remember { mutableStateOf(false) }
        var serviceSpecialty by remember { mutableStateOf("") }
        var showServiceSpecialtyDropdown by remember { mutableStateOf(false) }
        var customServiceSpecialty by remember { mutableStateOf("") }
        var paymentModel by remember { mutableStateOf("Fixed Price") }
        var showPaymentModelDropdown by remember { mutableStateOf(false) }
        var salaryMin by remember { mutableStateOf("") }
        var salaryMax by remember { mutableStateOf("") }
        var availableHours by remember { mutableStateOf("Flexible / 24-7") }
        var showAvailableHoursDropdown by remember { mutableStateOf(false) }
        var deliveryTime by remember { mutableStateOf("Same Day (24h)") }
        var showDeliveryTimeDropdown by remember { mutableStateOf(false) }
        var experienceLevel by remember { mutableStateOf("Certified / Expert") }
        var workMode by remember { mutableStateOf("On-Site") }
        var skillsInput by remember { mutableStateOf("") }
        var portfolioUrl by remember { mutableStateOf("") }
        // Endocard previews: real size, and whether buyers can try it on / see it in their space
        var dimensions by remember { mutableStateOf("") }
        var tryOnSetting by remember { mutableStateOf("auto") } // auto | outfit | room | off

        // Edit existing product images support
        var editingImageSlot by remember { mutableStateOf<Int?>(null) }
        val localImageBytesBySlot = remember { mutableStateMapOf<Int, ByteArray>() }
        var isLoadingImageForEdit by remember { mutableStateOf(false) }

        var selectedMainCategory by remember { mutableStateOf("") }
        var showMainCategoryDropdown by remember { mutableStateOf(false) }

        var selectedSubCategory by remember { mutableStateOf("") }
        var showSubCategoryDropdown by remember { mutableStateOf(false) }

        var isLoadingEdit by remember { mutableStateOf(productIdToEdit != null) }

        LaunchedEffect(productIdToEdit, draft) {
            if (productIdToEdit == null && draft != null) {
                // Prefilled by Endocard: everything stays editable before publishing
                productName = draft.name
                productDescription = draft.description
                price = draft.price
                if (draft.currency.isNotBlank()) currency = draft.currency.uppercase()
                if (draft.mainCategory in CASCADEA_MAIN_CATEGORIES) selectedMainCategory = draft.mainCategory
                if (draft.subCategory.isNotBlank()) selectedSubCategory = draft.subCategory
                if (uploadedImages.isEmpty()) uploadedImages.addAll(draft.imageUrls)
            }
            if (productIdToEdit != null) {
                try {
                    val p = Supabase.fetchProductDetails(productIdToEdit)
                    if (p != null) {
                        productName = p.name
                        productDescription = p.description ?: ""
                        uploadedImages.clear()
                        uploadedImages.addAll(p.mediaUrls)
                        price = p.currentPrice.toString()
                        regularPrice = p.regularPrice?.toString() ?: ""
                        currency = p.currency
                        p.mainCategory?.let { selectedMainCategory = it }
                        p.subCategory?.let { selectedSubCategory = it }
                        p.serviceCategory?.let { serviceSpecialty = it }
                        p.paymentModel?.let { paymentModel = it }
                        p.salaryMin?.let { salaryMin = it.toString() }
                        p.salaryMax?.let { salaryMax = it.toString() }
                        p.availableHours?.let { availableHours = it }
                        p.deliveryTime?.let { deliveryTime = it }
                        p.experienceLevel?.let { experienceLevel = it }
                        p.workMode?.let { workMode = it }
                        p.skills?.let { skillsInput = it.joinToString(", ") }
                        p.portfolioUrl?.let { portfolioUrl = it }
                        p.dimensions?.let { dimensions = it }
                        tryOnSetting = p.tryOn ?: "auto"
                    }
                } catch (e: Exception) {
                    println("Error fetching product to edit: ${e.message}")
                } finally {
                    isLoadingEdit = false
                }
            }
        }
        
        var showImageSourceDialog by remember { mutableStateOf(false) }
        var isUploading by remember { mutableStateOf(false) }
        // per-slot progress for uploadedImages
        val productUploadProgresses = remember { mutableStateListOf<Float>() }
        
        val handleImagePicked: (ByteArray?) -> Unit = { bytes ->
            if (bytes != null) {
                // Run compression and upload on IO dispatcher to avoid blocking UI
                coroutineScope.launch {
                    // register slot
                    val slotIndex = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        productUploadProgresses.add(0f)
                        productUploadProgresses.lastIndex
                    }
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isUploading = true }
                        val url = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            val compressed = compressImage(bytes)
                            R2Uploader.uploadMedia(compressed, "product", "image/jpeg", "jpg") { sent, total ->
                                val pct = if (total > 0) sent.toFloat() / total.toFloat() else 0f
                                kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { productUploadProgresses[slotIndex] = pct } }
                            }
                        }
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            val targetReplace = editingImageSlot
                            if (targetReplace != null && targetReplace in uploadedImages.indices) {
                                uploadedImages[targetReplace] = url
                                localImageBytesBySlot[targetReplace] = bytes
                            } else if (uploadedImages.size < 3) {
                                val newIdx = uploadedImages.size
                                uploadedImages.add(url)
                                localImageBytesBySlot[newIdx] = bytes
                            }
                            editingImageSlot = null
                            productUploadProgresses[slotIndex] = 1f
                        }
                    } catch (e: Exception) {
                        println("Upload failed: ${e.message}")
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { productUploadProgresses[slotIndex] = 0f }
                    } finally {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isUploading = productUploadProgresses.any { it in 0f..0.999f } }
                    }
                }
            }
        }
        
        var pendingProductPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
        val cameraLauncher = rememberCameraLauncher(onImagePicked = { bytes ->
            if (bytes != null) pendingProductPhotoBytes = bytes
        })
        val galleryLauncher = rememberGalleryLauncher(onImagePicked = { bytes ->
            if (bytes != null) pendingProductPhotoBytes = bytes
        })

        if (pendingProductPhotoBytes != null) {
            com.nephclick.eyefield.ui.components.ProPhotoEditorDialog(
                imageBytes = pendingProductPhotoBytes!!,
                basicMode = true,
                onDismiss = {
                    pendingProductPhotoBytes = null
                    editingImageSlot = null
                },
                onApply = { editedBytes ->
                    pendingProductPhotoBytes = null
                    handleImagePicked(editedBytes)
                }
            )
        }
        
        var selectedCondition by remember { mutableStateOf("") }
        val conditions = listOf("New", "Used", "Refurbished")
        
        val availableCountries = listOf(
            "Afghanistan", "Albania", "Algeria", "Andorra", "Angola", "Antigua and Barbuda", "Argentina", "Armenia", "Australia", "Austria",
            "Azerbaijan", "Bahamas", "Bahrain", "Bangladesh", "Barbados", "Belarus", "Belgium", "Belize", "Benin", "Bhutan",
            "Bolivia", "Bosnia and Herzegovina", "Botswana", "Brazil", "Brunei", "Bulgaria", "Burkina Faso", "Burundi", "Côte d'Ivoire", "Cabo Verde",
            "Cambodia", "Cameroon", "Canada", "Central African Republic", "Chad", "Chile", "China", "Colombia", "Comoros", "Congo (Congo-Brazzaville)",
            "Costa Rica", "Croatia", "Cuba", "Cyprus", "Czechia (Czech Republic)", "Democratic Republic of the Congo", "Denmark", "Djibouti", "Dominica", "Dominican Republic",
            "Ecuador", "Egypt", "El Salvador", "Equatorial Guinea", "Eritrea", "Estonia", "Eswatini (fmr. 'Swaziland')", "Ethiopia", "Fiji", "Finland",
            "France", "Gabon", "Gambia", "Georgia", "Germany", "Ghana", "Greece", "Grenada", "Guatemala", "Guinea",
            "Guinea-Bissau", "Guyana", "Haiti", "Holy See", "Honduras", "Hungary", "Iceland", "India", "Indonesia", "Iran",
            "Iraq", "Ireland", "Israel", "Italy", "Jamaica", "Japan", "Jordan", "Kazakhstan", "Kenya", "Kiribati",
            "Kuwait", "Kyrgyzstan", "Laos", "Latvia", "Lebanon", "Lesotho", "Liberia", "Libya", "Liechtenstein", "Lithuania",
            "Luxembourg", "Madagascar", "Malawi", "Malaysia", "Maldives", "Mali", "Malta", "Marshall Islands", "Mauritania", "Mauritius",
            "Mexico", "Micronesia", "Moldova", "Monaco", "Mongolia", "Montenegro", "Morocco", "Mozambique", "Myanmar (formerly Burma)", "Namibia",
            "Nauru", "Nepal", "Netherlands", "New Zealand", "Nicaragua", "Niger", "Nigeria", "North Korea", "North Macedonia", "Norway",
            "Oman", "Pakistan", "Palau", "Palestine State", "Panama", "Papua New Guinea", "Paraguay", "Peru", "Philippines", "Poland",
            "Portugal", "Qatar", "Romania", "Russia", "Rwanda", "Saint Kitts and Nevis", "Saint Lucia", "Saint Vincent and the Grenadines", "Samoa", "San Marino",
            "Sao Tome and Principe", "Saudi Arabia", "Senegal", "Serbia", "Seychelles", "Sierra Leone", "Singapore", "Slovakia", "Slovenia", "Solomon Islands",
            "Somalia", "South Africa", "South Korea", "South Sudan", "Spain", "Sri Lanka", "Sudan", "Suriname", "Sweden", "Switzerland",
            "Syria", "Tajikistan", "Tanzania", "Thailand", "Timor-Leste", "Togo", "Tonga", "Trinidad and Tobago", "Tunisia", "Turkey",
            "Turkmenistan", "Tuvalu", "Uganda", "Ukraine", "United Arab Emirates", "United Kingdom", "United States of America", "Uruguay", "Uzbekistan", "Vanuatu",
            "Venezuela", "Vietnam", "Yemen", "Zambia", "Zimbabwe"
        )
        val selectedCountries = remember { mutableStateListOf<String>() }
        var showCountryDropdown by remember { mutableStateOf(false) }
        
        var isLimitedEdition by remember { mutableStateOf(false) }
        var deadline by remember { mutableStateOf("") }
        
        val selectedColors = remember { mutableStateListOf<Color>() }
        
        val availableColors = listOf(
            Color.Black, Color.White, Color.Red, Color.Blue, 
            Color.Green, Color.Yellow, Color.Gray, Color(0xFFFF9800)
        )

        val categories = mapOf(
            "House and equipment" to listOf("Furniture", "Kitchenware", "Decor", "Services"),
            "Electronique & Tech" to listOf("Phones", "Laptops", "Accessories", "Services"),
            "Fashion & Women Accessories" to listOf("Clothing", "Shoes", "Jewelry", "Services"),
            "Vehicle" to listOf("Cars", "Motorcycles", "Parts", "Services"),
            "Art & Craft" to listOf("Paintings", "Sculptures", "Handmade", "Services"),
            "Real Estate" to listOf("Houses", "Land", "Rentals", "Services"),
            "Hardware" to listOf("Tools", "Materials", "Plumbing", "Services"),
            "Accomondation" to listOf("Hotels", "Apartments", "Hostels", "Services"),
            "Services" to listOf(
                "Electrician & Wiring",
                "Security System & CCTV Install",
                "Plumbing & Water Systems",
                "AC / HVAC & Appliance Repair",
                "Solar & Generator Setup",
                "Car / Equipment Rental & Hire",
                "Web & App Development",
                "Graphic Design & Branding",
                "Video & Photo Editing",
                "Digital Marketing & SEO",
                "Writing & Translation",
                "Tutoring & Coaching",
                "Consulting & Finance",
                "Other Services"
            ),
            "Others" to listOf("Miscellaneous", "Services")
        )

        val isServiceMode = selectedMainCategory == "Services" || selectedSubCategory == "Services"
        val offeringTypes = listOf(
            "On-Site Service / Trade",
            "Rental / For Hire",
            "Online / Remote Service",
            "Consultation / Coaching"
        )
        val serviceSpecialtiesForCategory: List<String> = when (selectedMainCategory) {
            "Hardware" -> listOf(
                "Electrician & Wiring",
                "Security System & CCTV Install",
                "Plumbing & Pipework",
                "Solar & Generator Installation",
                "AC / HVAC Installation & Repair",
                "Carpentry, Welding & Masonry",
                "Tools & Heavy Equipment Rental / Hire",
                "Custom Service / Hire"
            )
            "House and equipment" -> listOf(
                "Home Cleaning & Deep Clean",
                "Electrician & Appliance Repair",
                "Security System & Smart Home Setup",
                "Interior Design & Renovation",
                "Furniture Moving & Assembly",
                "Event Tent, Chairs & Sound Rental / Hire",
                "Gardening & Landscaping",
                "Custom Service / Hire"
            )
            "Electronique & Tech" -> listOf(
                "Security System & CCTV Install",
                "Phone & Laptop Repair",
                "IT Support & Network Setup",
                "Web & Mobile App Development",
                "Camera / Drone / Audio Equipment Hire",
                "Smart TV & Satellite Installation",
                "Custom Service / Hire"
            )
            "Vehicle" -> listOf(
                "Car / SUV Rental (For Hire)",
                "Van / Truck / Moving Hire",
                "Private Driver / Chauffeur",
                "Auto Mechanic & Electrician",
                "Towing & Roadside Assistance",
                "Car Wash & Detailing",
                "Custom Service / Hire"
            )
            "Real Estate" -> listOf(
                "Property Management & Brokerage",
                "House / Office Rental & Leasing",
                "Construction & Architecture",
                "Security Guard & Access Control",
                "Land Surveying & Valuation",
                "Custom Service / Hire"
            )
            "Fashion & Women Accessories" -> listOf(
                "Tailoring & Custom Sewing",
                "Bridal / Suit / Dress Rental (For Hire)",
                "Makeup Artist & Hair Styling",
                "Personal Stylist & Wardrobe Consulting",
                "Custom Service / Hire"
            )
            "Art & Craft" -> listOf(
                "Photography & Videography",
                "Graphic Design & Branding",
                "Custom Murals & Portraits",
                "Event Decor & Stage Setup",
                "Music & Live Band / DJ Hire",
                "Custom Service / Hire"
            )
            "Accomondation" -> listOf(
                "Short-Stay / Airbnb Hosting",
                "Event Venue / Hall Rental (For Hire)",
                "Hospitality & Catering Services",
                "Airport Pickup & Tour Guide",
                "Custom Service / Hire"
            )
            else -> listOf(
                "Electrician & Wiring",
                "Security System & CCTV Install",
                "Plumbing & Water Systems",
                "AC / HVAC & Appliance Repair",
                "Equipment / Vehicle Rental (For Hire)",
                "Web & App Development",
                "Graphic Design & Video Editing",
                "Digital Marketing & SEO",
                "Virtual Assistant & Admin",
                "Tutoring & Coaching",
                "Consulting & Accounting",
                "Custom Service / Hire"
            )
        }
        val paymentModels = listOf(
            "Fixed Price",
            "Hourly Rate",
            "Per Day (Rental / Hire)",
            "Per Week (Rental / Hire)",
            "Monthly Retainer",
            "Call-Out / Inspection Fee",
            "Negotiable"
        )
        val availableHoursOptions = listOf(
            "24/7 Emergency & On-Call",
            "Full-Time (Mon-Fri 8AM-6PM)",
            "Weekdays & Saturdays",
            "Part-Time (20h/wk)",
            "Evenings & Weekends",
            "Flexible / By Appointment"
        )
        val deliveryTimeOptions = listOf(
            "Emergency / Immediate",
            "Same Day (24h)",
            "2-3 Days",
            "1 Week",
            "2 Weeks",
            "By Appointment / Custom"
        )
        val experienceLevels = listOf("Entry Level", "Intermediate", "Certified / Expert")
        val workModes = listOf("On-Site", "100% Remote / Online", "Hybrid / Pickup & Delivery")

        val needsCondition = !isServiceMode && selectedMainCategory in listOf("Electronique & Tech", "Vehicle", "Hardware")
        val needsColor = !isServiceMode && selectedMainCategory in listOf("Electronique & Tech", "Fashion & Women Accessories", "Vehicle")

        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text(if (productIdToEdit != null) stringResource(Res.string.edit_product) else stringResource(Res.string.create_product), fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        TextButton(onClick = { navigator.pop() }) { Text(stringResource(Res.string.back)) }
                    }
                    ,
                    actions = {
                        if (isUploading) {
                            val pctF = if (productUploadProgresses.isNotEmpty()) productUploadProgresses.maxOrNull() ?: 0f else 0f
                            val pct = (pctF * 100).toInt()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(progress = pctF, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("$pct%", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (isLoadingEdit) {
                    Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                
                // Image Upload Section (supports editing, replacing, and deleting existing images)
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (isServiceMode) "Service Cover / Portfolio Images (Max 3)" else stringResource(Res.string.product_media_max),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (i in 0 until 3) {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable {
                                        if (isUploading || isLoadingImageForEdit) return@clickable
                                        if (i < uploadedImages.size) {
                                            editingImageSlot = i
                                            val cached = localImageBytesBySlot[i]
                                            if (cached != null) {
                                                pendingProductPhotoBytes = cached
                                            } else {
                                                isLoadingImageForEdit = true
                                                val targetUrl = uploadedImages[i]
                                                coroutineScope.launch {
                                                    val fetchedBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                                        try {
                                                            io.ktor.client.HttpClient().use { http ->
                                                                http.get(targetUrl).readRawBytes()
                                                            }
                                                        } catch (_: Throwable) { null }
                                                    }
                                                    isLoadingImageForEdit = false
                                                    if (fetchedBytes != null && fetchedBytes.isNotEmpty()) {
                                                        localImageBytesBySlot[i] = fetchedBytes
                                                        pendingProductPhotoBytes = fetchedBytes
                                                    } else {
                                                        showImageSourceDialog = true
                                                    }
                                                }
                                            }
                                        } else if (i == uploadedImages.size && uploadedImages.size < 3) {
                                            editingImageSlot = null
                                            showImageSourceDialog = true
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (i < uploadedImages.size) {
                                    AsyncImage(
                                        model = uploadedImages[i],
                                        contentDescription = "Uploaded Image",
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    // Remove image badge (top-right)
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.65f),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(22.dp)
                                            .clickable {
                                                uploadedImages.removeAt(i)
                                                localImageBytesBySlot.clear()
                                            }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text("×", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    // Edit image pill (bottom)
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color.Black.copy(alpha = 0.65f),
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 4.dp)
                                    ) {
                                        Text(
                                            text = "Edit",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (i == uploadedImages.size && (isUploading || isLoadingImageForEdit)) {
                                    val pct = productUploadProgresses.getOrNull(i) ?: 0f
                                    if (pct > 0f) CircularProgressIndicator(progress = pct, modifier = Modifier.size(24.dp)) else CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                } else if (i == uploadedImages.size) {
                                    Text("+", style = MaterialTheme.typography.headlineMedium)
                                }
                            }
                        }
                    }
                }

                if (showImageSourceDialog) {
                    AlertDialog(
                        onDismissRequest = { showImageSourceDialog = false },
                        title = { Text(stringResource(Res.string.select_image_source)) },
                        text = { Text(stringResource(Res.string.where_to_pick_image)) },
                        confirmButton = {
                            TextButton(onClick = {
                                showImageSourceDialog = false
                                cameraLauncher()
                            }) { Text(stringResource(Res.string.camera)) }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                showImageSourceDialog = false
                                galleryLauncher()
                            }) { Text(stringResource(Res.string.gallery)) }
                        }
                    )
                }

                OutlinedTextField(
                    value = productName,
                    onValueChange = { productName = it },
                    label = { Text(stringResource(Res.string.product_name_req)) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = productDescription,
                    onValueChange = { productDescription = it },
                    label = { Text(stringResource(Res.string.product_desc_req)) },
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    shape = RoundedCornerShape(12.dp),
                    maxLines = 5
                )

                // Main Category
                ExposedDropdownMenuBox(
                    expanded = showMainCategoryDropdown,
                    onExpandedChange = { showMainCategoryDropdown = it }
                ) {
                    OutlinedTextField(
                        value = selectedMainCategory,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(Res.string.main_category_req)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showMainCategoryDropdown) },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = showMainCategoryDropdown,
                        onDismissRequest = { showMainCategoryDropdown = false }
                    ) {
                        categories.keys.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    selectedMainCategory = cat
                                    selectedSubCategory = ""
                                    showMainCategoryDropdown = false
                                }
                            )
                        }
                    }
                }

                // Sub Category
                if (selectedMainCategory.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = showSubCategoryDropdown,
                        onExpandedChange = { showSubCategoryDropdown = it }
                    ) {
                        OutlinedTextField(
                            value = selectedSubCategory,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(Res.string.subcategory)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showSubCategoryDropdown) },
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                        ExposedDropdownMenu(
                            expanded = showSubCategoryDropdown,
                            onDismissRequest = { showSubCategoryDropdown = false }
                        ) {
                            categories[selectedMainCategory]?.forEach { subCat ->
                                DropdownMenuItem(
                                    text = { Text(subCat) },
                                    onClick = {
                                        selectedSubCategory = subCat
                                        showSubCategoryDropdown = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (isServiceMode) {
                    // Dynamic Online Services Form
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "Services, Trades & Rentals / Hire Details",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )

                            // Offering Type Dropdown (Service/Trade vs Rental/Hire vs Online vs Consulting)
                            ExposedDropdownMenuBox(
                                expanded = showOfferingTypeDropdown,
                                onExpandedChange = { showOfferingTypeDropdown = it }
                            ) {
                                OutlinedTextField(
                                    value = serviceOfferingType,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Offering Type (Service / Rental / Hire)") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showOfferingTypeDropdown) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                ExposedDropdownMenu(
                                    expanded = showOfferingTypeDropdown,
                                    onDismissRequest = { showOfferingTypeDropdown = false }
                                ) {
                                    offeringTypes.forEach { ot ->
                                        DropdownMenuItem(
                                            text = { Text(ot) },
                                            onClick = { serviceOfferingType = ot; showOfferingTypeDropdown = false }
                                        )
                                    }
                                }
                            }

                            // Specific Service / Hire Specialty Dropdown (e.g. Electrician, Security System Install, Rental...)
                            ExposedDropdownMenuBox(
                                expanded = showServiceSpecialtyDropdown,
                                onExpandedChange = { showServiceSpecialtyDropdown = it }
                            ) {
                                OutlinedTextField(
                                    value = serviceSpecialty.ifBlank { "Select service or rental type..." },
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Service / Hire Specialty") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showServiceSpecialtyDropdown) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                ExposedDropdownMenu(
                                    expanded = showServiceSpecialtyDropdown,
                                    onDismissRequest = { showServiceSpecialtyDropdown = false }
                                ) {
                                    serviceSpecialtiesForCategory.forEach { spec ->
                                        DropdownMenuItem(
                                            text = { Text(spec) },
                                            onClick = { serviceSpecialty = spec; showServiceSpecialtyDropdown = false }
                                        )
                                    }
                                }
                            }

                            if (serviceSpecialty == "Custom Service / Hire") {
                                OutlinedTextField(
                                    value = customServiceSpecialty,
                                    onValueChange = { customServiceSpecialty = it },
                                    label = { Text("Specify your service or rental item") },
                                    placeholder = { Text("e.g. Solar Inverter Repair, Crane Hire, CCTV") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }

                            // Payment Model Dropdown
                            ExposedDropdownMenuBox(
                                expanded = showPaymentModelDropdown,
                                onExpandedChange = { showPaymentModelDropdown = it }
                            ) {
                                OutlinedTextField(
                                    value = paymentModel,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Payment / Pricing Model") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showPaymentModelDropdown) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                ExposedDropdownMenu(
                                    expanded = showPaymentModelDropdown,
                                    onDismissRequest = { showPaymentModelDropdown = false }
                                ) {
                                    paymentModels.forEach { pm ->
                                        DropdownMenuItem(
                                            text = { Text(pm) },
                                            onClick = { paymentModel = pm; showPaymentModelDropdown = false }
                                        )
                                    }
                                }
                            }

                            // Salary / Payment Range (Min & Max)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = salaryMin,
                                    onValueChange = { salaryMin = it },
                                    label = { Text("Min Rate ($currency)") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = salaryMax,
                                    onValueChange = { salaryMax = it },
                                    label = { Text("Max Rate ($currency)") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }

                            // Available Hours Dropdown
                            ExposedDropdownMenuBox(
                                expanded = showAvailableHoursDropdown,
                                onExpandedChange = { showAvailableHoursDropdown = it }
                            ) {
                                OutlinedTextField(
                                    value = availableHours,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Available Hours / Schedule") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showAvailableHoursDropdown) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                ExposedDropdownMenu(
                                    expanded = showAvailableHoursDropdown,
                                    onDismissRequest = { showAvailableHoursDropdown = false }
                                ) {
                                    availableHoursOptions.forEach { hr ->
                                        DropdownMenuItem(
                                            text = { Text(hr) },
                                            onClick = { availableHours = hr; showAvailableHoursDropdown = false }
                                        )
                                    }
                                }
                            }

                            // Delivery / Turnaround Time Dropdown
                            ExposedDropdownMenuBox(
                                expanded = showDeliveryTimeDropdown,
                                onExpandedChange = { showDeliveryTimeDropdown = it }
                            ) {
                                OutlinedTextField(
                                    value = deliveryTime,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Delivery / Turnaround Time") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showDeliveryTimeDropdown) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                ExposedDropdownMenu(
                                    expanded = showDeliveryTimeDropdown,
                                    onDismissRequest = { showDeliveryTimeDropdown = false }
                                ) {
                                    deliveryTimeOptions.forEach { dt ->
                                        DropdownMenuItem(
                                            text = { Text(dt) },
                                            onClick = { deliveryTime = dt; showDeliveryTimeDropdown = false }
                                        )
                                    }
                                }
                            }

                            // Experience Level Chips
                            Text("Experience Level", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                experienceLevels.forEach { lvl ->
                                    FilterChip(
                                        selected = experienceLevel == lvl,
                                        onClick = { experienceLevel = lvl },
                                        label = { Text(lvl, maxLines = 1) }
                                    )
                                }
                            }

                            // Work Mode Chips
                            Text("Work Mode", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                workModes.forEach { wm ->
                                    FilterChip(
                                        selected = workMode == wm,
                                        onClick = { workMode = wm },
                                        label = { Text(wm, maxLines = 1) }
                                    )
                                }
                            }

                            // Skills / Tools
                            OutlinedTextField(
                                value = skillsInput,
                                onValueChange = { skillsInput = it },
                                label = { Text("Skills & Tools (comma-separated)") },
                                placeholder = { Text("e.g. Figma, React, Video Editing, SEO") },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )

                            // Portfolio / Website Link
                            OutlinedTextField(
                                value = portfolioUrl,
                                onValueChange = { portfolioUrl = it },
                                label = { Text("Portfolio / Website URL (Optional)") },
                                placeholder = { Text("https://...") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    }
                }

                if (needsCondition) {
                    Text(stringResource(Res.string.item_condition), style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        conditions.forEach { condition ->
                            FilterChip(
                                selected = selectedCondition == condition,
                                onClick = { selectedCondition = condition },
                                label = { Text(condition) }
                            )
                        }
                    }
                }

                if (needsColor) {
                    Text(stringResource(Res.string.select_colors), style = MaterialTheme.typography.titleSmall)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        availableColors.forEach { color ->
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(color)
                                    .clickable {
                                        if (selectedColors.contains(color)) selectedColors.remove(color)
                                        else selectedColors.add(color)
                                    }
                                    .padding(4.dp)
                            ) {
                                if (selectedColors.contains(color)) {
                                    Box(
                                        modifier = Modifier.fillMaxSize().clip(CircleShape).background(Color.White.copy(alpha = 0.5f))
                                    )
                                }
                            }
                        }
                    }
                }

                // Country Selector
                Box {
                    OutlinedTextField(
                        value = if (selectedCountries.isEmpty()) stringResource(Res.string.select_countries) else selectedCountries.joinToString(", "),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(Res.string.sell_to_countries_req)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showCountryDropdown) },
                        modifier = Modifier.fillMaxWidth().clickable { showCountryDropdown = true },
                        enabled = false, // disable text input to capture click on Box
                        colors = OutlinedTextFieldDefaults.colors(
                            disabledTextColor = MaterialTheme.colorScheme.onSurface,
                            disabledBorderColor = MaterialTheme.colorScheme.outline,
                            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Box(modifier = Modifier.matchParentSize().clickable { showCountryDropdown = true })
                    
                    DropdownMenu(
                        expanded = showCountryDropdown,
                        onDismissRequest = { showCountryDropdown = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.select_all_countries)) },
                            onClick = {
                                selectedCountries.clear()
                                selectedCountries.addAll(availableCountries)
                                showCountryDropdown = false
                            }
                        )
                        availableCountries.forEach { country ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = selectedCountries.contains(country),
                                            onCheckedChange = null
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(country)
                                    }
                                },
                                onClick = {
                                    if (selectedCountries.contains(country)) selectedCountries.remove(country)
                                    else selectedCountries.add(country)
                                }
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = price,
                        onValueChange = { price = it },
                        label = { Text(stringResource(Res.string.price_req)) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    
                    Box(modifier = Modifier.fillMaxHeight().width(108.dp)) {
                        OutlinedButton(
                            onClick = { currencySearchQuery = ""; showCurrencyDropdown = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = "${currencyFlags[currency] ?: "🌐"} $currency",
                                maxLines = 1,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (showCurrencyDropdown) {
                    val filteredCurrencies = remember(currencySearchQuery) {
                        val q = currencySearchQuery.trim().lowercase()
                        if (q.isEmpty()) currencies
                        else currencies.filter { code ->
                            code.lowercase().contains(q) ||
                                (currencyNames[code]?.lowercase()?.contains(q) == true)
                        }
                    }
                    AlertDialog(
                        onDismissRequest = { showCurrencyDropdown = false },
                        title = { Text(stringResource(Res.string.select_currency), fontWeight = FontWeight.Bold) },
                        text = {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = currencySearchQuery,
                                    onValueChange = { currencySearchQuery = it },
                                    placeholder = { Text(stringResource(Res.string.search_currency_placeholder)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 320.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    filteredCurrencies.forEach { curr ->
                                        val isSelected = curr == currency
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    currency = curr
                                                    showCurrencyDropdown = false
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = currencyNames[curr] ?: "${currencyFlags[curr] ?: "🌐"} $curr",
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                                if (isSelected) {
                                                    Text("✓", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showCurrencyDropdown = false }) {
                                Text(stringResource(Res.string.cancel))
                            }
                        }
                    )
                }
                
                if (!isServiceMode) {
                    // Size: lets "See it in your space" draw the item at its real size, and helps buyers
                    OutlinedTextField(
                        value = dimensions,
                        onValueChange = { dimensions = it.take(80) },
                        label = { Text(stringResource(Res.string.product_dimensions)) },
                        placeholder = { Text(stringResource(Res.string.product_dimensions_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    // Endocard preview for buyers
                    Text(stringResource(Res.string.product_tryon_setting), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "auto" to Res.string.product_tryon_auto,
                            "outfit" to Res.string.tryon_outfit_title,
                            "room" to Res.string.tryon_room_title,
                            "off" to Res.string.product_tryon_off
                        ).forEach { (value, label) ->
                            FilterChip(
                                selected = tryOnSetting == value,
                                onClick = { tryOnSetting = value },
                                label = { Text(stringResource(label)) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = regularPrice,
                        onValueChange = { regularPrice = it },
                        label = { Text(stringResource(Res.string.regular_price_opt)) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isLimitedEdition, onCheckedChange = { isLimitedEdition = it })
                        Text(stringResource(Res.string.limited_edition_opt))
                    }

                    if (isLimitedEdition) {
                        Box {
                            OutlinedTextField(
                                value = deadline,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(Res.string.deadline_opt)) },
                                modifier = Modifier.fillMaxWidth().clickable { showDatePicker = true },
                                enabled = false, // disable to handle clicks
                                colors = OutlinedTextFieldDefaults.colors(
                                    disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                    disabledBorderColor = MaterialTheme.colorScheme.outline,
                                    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Box(modifier = Modifier.matchParentSize().clickable { showDatePicker = true })
                        }
                    }
                }

                if (showDatePicker) {
                    DatePickerDialog(
                        onDismissRequest = { showDatePicker = false },
                        confirmButton = {
                            TextButton(onClick = {
                                deadline = "2026-12-31" // Mock selected date
                                showDatePicker = false
                            }) { Text(stringResource(Res.string.ok)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDatePicker = false }) { Text(stringResource(Res.string.cancel)) }
                        }
                    ) {
                        // Mock Date picker content, in reality you would use rememberDatePickerState()
                        Column(modifier = Modifier.padding(24.dp)) {
                            Text(stringResource(Res.string.select_date), style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(16.dp))
                            Text("Mock Date: 2026-12-31", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }

                var isPublishing by remember { mutableStateOf(false) }
                var publishError by remember { mutableStateOf<String?>(null) }

                if (publishError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    ) {
                        Text(
                            text = publishError ?: "",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    enabled = !isPublishing && !isUploading,
                    onClick = {
                        val trimmedName = productName.trim()
                        val parsedMin = salaryMin.trim().replace(",", "").toDoubleOrNull()
                        val parsedMax = salaryMax.trim().replace(",", "").toDoubleOrNull()
                        val parsedPrice = price.trim().replace(",", "").toDoubleOrNull()
                            ?: if (isServiceMode) parsedMin ?: parsedMax else null
                        val sellerUid = Supabase.currentUserId()
                        when {
                            sellerUid.isNullOrBlank() -> {
                                publishError = "Please sign in before publishing."
                                return@Button
                            }
                            trimmedName.isBlank() -> {
                                publishError = if (isServiceMode) "Please enter a service title." else "Please enter a product name."
                                return@Button
                            }
                            parsedPrice == null || parsedPrice <= 0.0 -> {
                                publishError = if (isServiceMode) "Please enter a valid rate or payment range." else "Please enter a valid price."
                                return@Button
                            }
                        }
                        publishError = null
                        isPublishing = true
                        coroutineScope.launch {
                            try {
                                val parsedSkills = skillsInput.split(",")
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .takeIf { it.isNotEmpty() }
                                val resolvedSpecialty = when {
                                    serviceSpecialty == "Custom Service / Hire" && customServiceSpecialty.isNotBlank() ->
                                        "$serviceOfferingType · ${customServiceSpecialty.trim()}"
                                    serviceSpecialty.isNotBlank() ->
                                        "$serviceOfferingType · $serviceSpecialty"
                                    selectedSubCategory.isNotBlank() && selectedSubCategory != "Services" ->
                                        "$serviceOfferingType · $selectedSubCategory"
                                    else -> serviceOfferingType
                                }
                                val productToSave = Product(
                                    id = productIdToEdit ?: "",
                                    sellerId = sellerUid,
                                    name = trimmedName,
                                    description = productDescription.trim().takeIf { it.isNotBlank() },
                                    regularPrice = if (isServiceMode) null else regularPrice.trim().replace(",", "").toDoubleOrNull(),
                                    currentPrice = parsedPrice,
                                    currency = currency,
                                    isLimitedEdition = if (isServiceMode) false else isLimitedEdition,
                                    deadline = if (isServiceMode) null else deadline.takeIf { it.isNotBlank() },
                                    mainCategory = selectedMainCategory.takeIf { it.isNotBlank() },
                                    subCategory = selectedSubCategory.takeIf { it.isNotBlank() },
                                    availableColors = if (isServiceMode) emptyList() else selectedColors.map { "#" + it.value.toString(16).substring(0, 8) },
                                    mediaUrls = uploadedImages.toList(),
                                    listingType = if (isServiceMode) "service" else "product",
                                    serviceCategory = if (isServiceMode) resolvedSpecialty else null,
                                    paymentModel = if (isServiceMode) paymentModel else null,
                                    salaryMin = if (isServiceMode) (parsedMin ?: parsedPrice) else null,
                                    salaryMax = if (isServiceMode) (parsedMax ?: parsedPrice) else null,
                                    deliveryTime = if (isServiceMode) deliveryTime else null,
                                    availableHours = if (isServiceMode) availableHours else null,
                                    experienceLevel = if (isServiceMode) experienceLevel else null,
                                    workMode = if (isServiceMode) workMode else null,
                                    skills = if (isServiceMode) parsedSkills else null,
                                    portfolioUrl = if (isServiceMode) portfolioUrl.trim().takeIf { it.isNotBlank() } else null,
                                    dimensions = if (isServiceMode) null else dimensions.trim().takeIf { it.isNotBlank() },
                                    tryOn = if (isServiceMode) null else tryOnSetting.takeIf { it != "auto" }
                                )
                                val result = if (productIdToEdit != null) {
                                    Supabase.updateProduct(productToSave)
                                } else {
                                    Supabase.createProduct(productToSave)
                                }
                                if (result.isSuccess) {
                                    navigator.pop()
                                } else {
                                    publishError = result.exceptionOrNull()?.message ?: "Failed to publish product. Please try again."
                                }
                            } catch (e: Exception) {
                                publishError = e.message ?: "Failed to publish product."
                            } finally {
                                isPublishing = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    if (isPublishing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else if (productIdToEdit != null) {
                        Text(stringResource(Res.string.save_changes), style = MaterialTheme.typography.titleMedium)
                    } else if (isLimitedEdition) {
                        Text(stringResource(Res.string.last_sell), style = MaterialTheme.typography.titleMedium)
                    } else {
                        Text(stringResource(Res.string.publish), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
